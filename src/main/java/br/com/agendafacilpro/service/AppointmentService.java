package br.com.agendafacilpro.service;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import br.com.agendafacilpro.config.BookingIpMode;
import br.com.agendafacilpro.domain.AppUser;
import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.domain.AppointmentRules;
import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.domain.Customer;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.EstablishmentSettings;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.domain.TimeBlock;
import br.com.agendafacilpro.repo.AppointmentRepo;
import br.com.agendafacilpro.repo.CustomerRepo;
import br.com.agendafacilpro.repo.ProfessionalRepo;
import br.com.agendafacilpro.repo.ServiceItemRepo;
import br.com.agendafacilpro.repo.TimeBlockRepo;
import br.com.agendafacilpro.ui.AppointmentViewUtil;
import br.com.agendafacilpro.util.PhoneNormalizer;

@Service
public class AppointmentService {

    private static final String OVERLAP_CONSTRAINT = "ex_appointments_no_blocking_overlap";
    private static final SecureRandom TOKEN_RANDOM = new SecureRandom();

    private final AppointmentRepo appointments;
    private final CustomerRepo customers;
    private final ServiceItemRepo services;
    private final ProfessionalRepo professionals;
    private final TimeBlockRepo blocks;
    private final BookingGuardService guard;
    private final AppointmentViewUtil view;
    private final AppointmentAuditService audit;
    private final EstablishmentSettingsService settingsService;
    private final BusinessHoursService businessHours;
    private final Clock clock;
    private final TransactionOperations transactions;
    private BookingIpMode bookingIpMode = BookingIpMode.LEGACY_REMOTE_ADDR;
    private static final String UNAVAILABLE = "Não foi possível enviar agora. Fale com o estabelecimento pelo WhatsApp.";

    @Value("${app.booking-ip-mode:LEGACY_REMOTE_ADDR}")
    void configureBookingIpMode(String value) {
        bookingIpMode = BookingIpMode.parse(value);
    }

    public AppointmentService(AppointmentRepo a, CustomerRepo c, ServiceItemRepo s, ProfessionalRepo p, TimeBlockRepo b, BookingGuardService g, AppointmentViewUtil v, AppointmentAuditService audit, EstablishmentSettingsService settingsService, BusinessHoursService businessHours, Clock clock, TransactionOperations transactions) {
        appointments = a;
        customers = c;
        services = s;
        professionals = p;
        blocks = b;
        guard = g;
        view = v;
        this.audit = audit;
        this.settingsService = settingsService;
        this.businessHours = businessHours;
        this.clock = clock;
        this.transactions = transactions;
    }

    public enum SlotReason {
        AVAILABLE("Disponível"),
        PAST("Horário já passou"),
        CONFLICT("Indisponível no momento"),
        DOES_NOT_FIT("Esse serviço não cabe nesse horário"),
        BLOCKED("Horário bloqueado pelo estabelecimento"),
        CLOSED("Fora do horário de atendimento"),
        PROFESSIONAL_UNAVAILABLE("Profissional indisponível");

        private final String label;

        SlotReason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Slot(LocalTime start, LocalTime end, boolean available, SlotReason reasonCode, String reasonLabel, String suggestionText) {

    }

    public record Summary(String customer, String establishment, String establishmentSlug, String service, String professional, LocalDateTime start, LocalDateTime end, String status, String statusMessage, String nextStep, String whatsappUrl, boolean confirmed) {

    }

    private record SummaryCopy(String message, String nextStep) {
    }

    private record BookingTarget(ServiceItem serviceItem, Professional professional) {

    }

    /**
     * Lista horários públicos depois de expirar pendências antigas, evitando falsos bloqueios.
     */
    @Transactional
    public List<Slot> slots(Long est, Long serviceId, Long professionalId, LocalDate date) {
        expire(est);
        ServiceItem serviceItem = services.findByIdAndEstablishmentId(serviceId, est).orElseThrow();
        Professional professional = professionals.findByIdAndEstablishmentId(professionalId, est).orElseThrow();
        List<Slot> out = new ArrayList<>();
        var dailyHours = businessHours.hours(est, date).orElse(null);
        for (LocalTime t : businessHours.starts(dailyHours)) {
            LocalDateTime start = LocalDateTime.of(date, t);
            LocalDateTime end = start.plusMinutes(serviceItem.getDurationMinutes());
            SlotReason reason = slotReason(est, professional, serviceItem, start, end);
            out.add(new Slot(t, end.toLocalTime(), reason == SlotReason.AVAILABLE, reason, reason.label(), suggestionFor(est, serviceItem, professional, start, reason)));
        }
        return out;
    }

    /**
     * Revalida um horário escolhido no front-end sem salvar agendamento.
     */
    @Transactional
    public void validatePublicSlot(Establishment est, Long serviceId, Long professionalId, LocalDate date, LocalTime time) {
        expire(est.getId());
        BookingTarget target = bookingTarget(est.getId(), serviceId, professionalId);
        LocalDateTime start = LocalDateTime.of(date, time);
        LocalDateTime end = start.plusMinutes(target.serviceItem().getDurationMinutes());
        validateSubmittedSlot(est.getId(), target.professional(), target.serviceItem(), start, end);
    }

    /**
     * Cria solicitação pública sem conta do cliente e aplica as configurações antifraude do estabelecimento.
     */
    @Transactional(propagation = Propagation.NEVER)
    public Appointment create(Establishment est, Long serviceId, Long professionalId, LocalDate date, LocalTime time, String name, String phone, String ip, String honeypot) {
        return create(est, serviceId, professionalId, date, time, name, phone, ip, honeypot, null, null);
    }

    @Transactional(propagation = Propagation.NEVER)
    public Appointment create(Establishment est, Long serviceId, Long professionalId, LocalDate date,
                              LocalTime time, String name, String phone, String ip, String honeypot, String digest, String browser) {
        String attendeeName = validatedAttendeeName(name);
        BookingGuardService.Decision decision = admit(est, phone, ip, honeypot, digest, browser);
        if (!decision.allowed()) throw new InvalidRequestException(decision.message());

        return transactions.execute(status -> {
            appointments.lockEstablishmentSchedule(est.getId());
            if (digest != null) {
                var claim = appointments.submission(est.getId(), digest).orElseThrow();
                if (!claim.getAdmitted()) throw new InvalidRequestException("Revise o pedido novamente.");
                if (claim.getResult() != null) {
                    return appointments.findByIdAndEstablishmentId(claim.getResult(), est.getId()).orElseThrow();
                }
            }
            // Either sender may finish an interrupted admission. Recheck all booking rules under this lock.
            Appointment saved = createAfterCheck(est, serviceId, professionalId, date, time, attendeeName, decision,
                    ip, digest, browser);
            if (digest != null && appointments.completeSubmission(est.getId(), digest, saved.getId()) != 1) {
                throw new IllegalStateException("Não foi possível concluir a solicitação.");
            }
            return saved;
        });
    }

    BookingGuardService.Decision admit(Establishment est, String phone, String ip, String honeypot, String digest, String browser) {
        return transactions.execute(status -> {
            appointments.lockEstablishmentSchedule(est.getId());
            if (digest != null) {
                appointments.pruneSubmissions();
                var existing = appointments.submission(est.getId(), digest);
                if (existing.isPresent()) {
                    return new BookingGuardService.Decision(existing.get().getAdmitted(),
                            "Revise o pedido novamente.", PhoneNormalizer.digitsWithoutBrazilCountryCode(phone));
                }
            }
            appointments.pruneBudgets();
            var settings = settingsService.forEstablishment(est);
            boolean unknownIp = bookingIpMode == BookingIpMode.UNKNOWN;
            if (unknownIp && missingProtection(settings, digest, browser)) {
                return new BookingGuardService.Decision(false, UNAVAILABLE, "");
            }
            if (settings.isAttemptBudgetEnabled() && (browser == null || digest == null
                    || !appointments.reserveBudget(est.getId(), browser, settings.getTenantLimit(),
                            settings.getSessionLimit(), settings.getBudgetMinutes()))) {
                // No admission or claim. The same valid review can retry after the fixed window.
                return new BookingGuardService.Decision(false,
                        "Não foi possível enviar agora. Tente mais tarde ou fale com a loja pelo WhatsApp.", "");
            }
            var decision = unknownIp
                    ? guard.check(est, phone, ip, honeypot, false)
                    : guard.check(est, phone, ip, honeypot);
            if (digest != null) appointments.claim(est.getId(), digest, decision.allowed());
            return decision;
        });
    }

    private boolean missingProtection(EstablishmentSettings settings, String digest, String browser) {
        return settings == null || digest == null || digest.isBlank() || browser == null || browser.isBlank()
                || !settings.isProtectedBookingEnabled() || !settings.isAttemptBudgetEnabled()
                || settings.getPendingMinutesPerProfessionalDay() == null
                || settings.getPendingMinutesPerProfessionalDay() < 1
                || settings.getPendingMinutesPerProfessionalDay() > 1440
                || settings.getSessionLimit() == null || settings.getSessionLimit() < 1
                || settings.getTenantLimit() == null || settings.getTenantLimit() < settings.getSessionLimit()
                || settings.getTenantLimit() > 200 || settings.getBudgetMinutes() == null
                || settings.getBudgetMinutes() < 1 || settings.getBudgetMinutes() > 60;
    }

    private Appointment createAfterCheck(Establishment est, Long serviceId, Long professionalId,
                                         LocalDate date, LocalTime time, String attendeeName,
                                         BookingGuardService.Decision decision, String ip, String digest, String browser) {
        boolean unknown = bookingIpMode == BookingIpMode.UNKNOWN;
        EstablishmentSettings settings = unknown ? settingsService.lockForBooking(est.getId())
                : settingsService.forEstablishment(est);
        if (unknown && missingProtection(settings, digest, browser)) throw new InvalidRequestException(UNAVAILABLE);
        expireLocked(est.getId(), settings);
        BookingTarget target = bookingTarget(est.getId(), serviceId, professionalId);
        ServiceItem serviceItem = target.serviceItem();
        Professional professional = target.professional();
        LocalDateTime start = LocalDateTime.of(date, time);
        LocalDateTime end = start.plusMinutes(serviceItem.getDurationMinutes());
        validateSubmittedSlot(est.getId(), professional, serviceItem, start, end);
        if (appointments.countFutureByPhone(est.getId(), decision.normalizedPhone(), AppointmentRules.blockingStatuses(), LocalDateTime.now(clock)) >= settings.getMaxFutureAppointmentsPerPhone()) {
            throw new InvalidRequestException("Para marcar um novo horário, fale com o estabelecimento.");
        }

        // expireLocked already flushed expired rows under this same lock. Valid slots fit one local day.
        if (settings.isProtectedBookingEnabled()) {
            long remaining = (long) settings.getPendingMinutesPerProfessionalDay() - serviceItem.getDurationMinutes();
            BigDecimal occupied = appointments.pendingSeconds(est.getId(), professional.getId(),
                    date.atStartOfDay(), date.plusDays(1).atStartOfDay());
            if (occupied.compareTo(BigDecimal.valueOf(remaining * 60)) > 0) {
                throw new InvalidRequestException("Não foi possível reservar com este profissional neste dia. "
                        + "Escolha outra data ou fale com o estabelecimento pelo WhatsApp.");
            }
        }

        Optional<Customer> existing = customers.findByEstablishmentIdAndPhoneNormalized(est.getId(), decision.normalizedPhone());
        boolean isNew = existing.isEmpty();
        Customer customer = existing.orElseGet(Customer::new);
        if (customer.isBlocked() || customer.getNoShowCount() >= settings.getNoShowCountForBlock()) {
            throw new InvalidRequestException("Para marcar um novo horário, fale com o estabelecimento.");
        }
        if (isNew) {
            customer = saveNewContact(customer, est, decision.normalizedPhone(), attendeeName);
        }

        Appointment appointment = new Appointment();
        appointment.setEstablishment(est);
        appointment.setCustomer(customer);
        appointment.setAttendeeName(attendeeName);
        appointment.setServiceItem(serviceItem);
        appointment.setProfessional(professional);
        appointment.setStartAt(start);
        appointment.setEndAt(end);
        appointment.setPublicToken(newPublicToken());
        appointment.setClientIp(unknown ? null : ip);
        appointment.setStatus(requiresApproval(isNew, customer, serviceItem, settings) ? AppointmentStatus.PENDING_APPROVAL : AppointmentStatus.CONFIRMED);
        initializeBookingTimestamps(appointment);
        return saveBooking(appointment);
    }

    /**
     * Cria agendamento feito pelo dono no painel. Sempre grava como confirmado,
     * reutiliza cliente pelo telefone normalizado e aplica a mesma regra de conflito da agenda publica.
     */
    @Transactional
    public Appointment createManual(Establishment est, AppUser user, ManualAppointmentRequest request) {
        String attendeeName = validatedAttendeeName(request.customerName());
        expire(est.getId());
        String normalizedPhone = normalizePhone(request.customerPhone());
        BookingTarget target = bookingTarget(est.getId(), request.serviceId(), request.professionalId());
        ServiceItem serviceItem = target.serviceItem();
        Professional professional = target.professional();
        LocalDateTime start = LocalDateTime.of(request.date(), request.time());
        LocalDateTime end = start.plusMinutes(serviceItem.getDurationMinutes());
        validateSubmittedSlot(est.getId(), professional, serviceItem, start, end);

        Optional<Customer> existingCustomer = customers.findByEstablishmentIdAndPhoneNormalized(est.getId(), normalizedPhone);
        Customer customer = existingCustomer.orElseGet(Customer::new);
        if (customer.isBlocked() && !request.forceBlockedCustomer()) {
            throw new InvalidRequestException("Cliente bloqueado. Confirme que deseja reservar manualmente mesmo assim.");
        }
        if (existingCustomer.isEmpty()) {
            customer = saveNewContact(customer, est, normalizedPhone, attendeeName);
        }

        Appointment appointment = new Appointment();
        appointment.setEstablishment(est);
        appointment.setCustomer(customer);
        appointment.setAttendeeName(attendeeName);
        appointment.setServiceItem(serviceItem);
        appointment.setProfessional(professional);
        appointment.setStartAt(start);
        appointment.setEndAt(end);
        appointment.setPublicToken(newPublicToken());
        appointment.setStatus(AppointmentStatus.CONFIRMED);
        appointment.setClientIp("manual");
        appointment.setInternalNote(blankToNull(request.internalNote()));
        initializeBookingTimestamps(appointment);
        appointment = saveBooking(appointment);

        audit.record(appointment, user, "MANUAL_CREATE", manualAuditDetails(existingCustomer.isPresent(), customer));
        return appointment;
    }

    private Customer saveNewContact(Customer customer, Establishment establishment, String phone, String attendeeName) {
        customer.setEstablishment(establishment);
        customer.setName(attendeeName);
        customer.setPhoneNormalized(phone);
        return customers.save(customer);
    }

    private String validatedAttendeeName(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.length() < 2 || name.length() > 120) {
            throw new InvalidRequestException("Informe o nome de quem será atendido, com 2 a 120 caracteres.");
        }
        return name;
    }

    @Transactional(readOnly = true)
    public Summary summary(Establishment est, String publicToken) {
        Appointment appointment = appointments.findByEstablishmentIdAndPublicToken(est.getId(), publicToken)
                .orElseThrow(() -> new ResourceNotFoundException("Agendamento não encontrado."));
        String text = "Olá! Fiz uma solicitação de agendamento para " + appointment.getServiceItem().getName() + " com " + appointment.getProfessional().getName() + ".";
        String url = est.getWhatsapp() == null || est.getWhatsapp().isBlank()
                ? null
                : "https://wa.me/" + est.getWhatsapp() + "?text=" + URLEncoder.encode(text, StandardCharsets.UTF_8);
        AppointmentStatus status = appointment.getStatus();
        SummaryCopy copy = switch (status) {
            case PENDING_APPROVAL -> new SummaryCopy(
                    "Seu pedido foi recebido e aguarda confirmação do estabelecimento.",
                    "Consulte este comprovante para acompanhar a resposta.");
            case CONFIRMED -> new SummaryCopy(
                    "Seu horário foi confirmado.",
                    "Compareça na data e no horário indicados neste comprovante.");
            case COMPLETED -> new SummaryCopy(
                    "Seu atendimento foi concluído.",
                    "Para marcar outro atendimento, volte à página do estabelecimento.");
            case NO_SHOW -> new SummaryCopy(
                    "Foi registrada uma falta neste horário.",
                    "Se houver um engano, fale com o estabelecimento.");
            case CANCELLED -> new SummaryCopy(
                    "Este agendamento foi cancelado.",
                    "Se ainda precisar de atendimento, volte à página do estabelecimento e escolha outro horário.");
            case EXPIRED -> new SummaryCopy(
                    "Este pedido expirou sem confirmação.",
                    "Para pedir outro horário, volte à página do estabelecimento.");
        };
        return new Summary(appointment.getDisplayAttendeeName(), est.getName(), est.getSlug(),
                appointment.getServiceItem().getName(), appointment.getProfessional().getName(),
                appointment.getStartAt(), appointment.getEndAt(), view.statusLabel(status),
                copy.message(), copy.nextStep(), url, status == AppointmentStatus.CONFIRMED);
    }

    @Transactional(readOnly = true)
    public long countAppointmentsForService(Long establishmentId, Long serviceId) {
        return appointments.countByEstablishmentIdAndServiceItemId(establishmentId, serviceId);
    }

    @Transactional(readOnly = true)
    public long countAppointmentsForProfessional(Long establishmentId, Long professionalId) {
        return appointments.countByEstablishmentIdAndProfessionalId(establishmentId, professionalId);
    }

    /**
     * Aprova uma reserva pendente após revalidar conflito, porque o horário pode ter mudado desde a solicitação.
     */
    @Transactional
    public void approve(Long id, Long est) {
        approve(id, est, null);
    }

    @Transactional
    public void approve(Long id, Long est, AppUser user) {
        appointments.lockEstablishmentSchedule(est);
        Appointment appointment = owned(id, est);
        if (appointment.getStatus() != AppointmentStatus.PENDING_APPROVAL) {
            throw new StateConflictException("Essa reserva não está pendente.");
        }
        EstablishmentSettings settings = settingsService.forEstablishmentId(est);
        if (isExpiredPending(appointment, settings, LocalDateTime.now(clock))) {
            appointment.setStatus(AppointmentStatus.EXPIRED);
            appointment.setCancellationReason("Reserva pendente expirou antes da aprovação");
            throw new StateConflictException("Essa reserva pendente expirou antes da aprovação. O horário voltou a ficar disponível.");
        }
        noConflict(est, appointment.getProfessional().getId(), appointment.getStartAt(), appointment.getEndAt(), appointment.getId());
        appointment.setStatus(AppointmentStatus.CONFIRMED);
        appointment.setApprovedAt(LocalDateTime.now(clock));
        recordAudit(appointment, user, "APPROVE", "Reserva aprovada pelo painel");
    }

    /**
     * Rejeitar uma pendência encerra a solicitação e libera o horário para novas reservas.
     */
    @Transactional
    public void reject(Long id, Long est) {
        reject(id, est, null);
    }

    @Transactional
    public void reject(Long id, Long est, AppUser user) {
        Appointment appointment = owned(id, est);
        if (appointment.getStatus() != AppointmentStatus.PENDING_APPROVAL) {
            throw new StateConflictException("Somente reservas pendentes podem ser recusadas.");
        }
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancellationReason("Recusado pelo estabelecimento");
        recordAudit(appointment, user, "REJECT", "Reserva recusada; horário liberado");
    }

    /**
     * Cancelamento administrativo mantém histórico, mas remove o bloqueio do horário.
     */
    @Transactional
    public void cancel(Long id, Long est, String reason) {
        cancel(id, est, reason, null);
    }

    @Transactional
    public void cancel(Long id, Long est, String reason, AppUser user) {
        Appointment appointment = owned(id, est);
        if (appointment.getStatus() != AppointmentStatus.CONFIRMED && appointment.getStatus() != AppointmentStatus.PENDING_APPROVAL) {
            throw new StateConflictException("Esse agendamento já está encerrado.");
        }
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancellationReason(reason == null || reason.isBlank() ? "Cancelado pelo estabelecimento" : reason.trim());
        recordAudit(appointment, user, "CANCEL", "Agendamento cancelado; horário liberado");
    }

    @Transactional
    public void complete(Long id, Long est) {
        complete(id, est, null);
    }

    @Transactional
    public void complete(Long id, Long est, AppUser user) {
        Appointment appointment = owned(id, est);
        if (appointment.getStatus() != AppointmentStatus.CONFIRMED) {
            throw new StateConflictException("Somente confirmados podem ser concluídos.");
        }
        appointment.setStatus(AppointmentStatus.COMPLETED);
        appointment.setCompletedAt(LocalDateTime.now(clock));
        recordAudit(appointment, user, "COMPLETE", "Atendimento concluido pelo painel");
    }

    /**
     * Registra falta e incrementa o contador usado para regras futuras configuráveis.
     */
    @Transactional
    public void noShow(Long id, Long est) {
        noShow(id, est, null);
    }

    @Transactional
    public void noShow(Long id, Long est, AppUser user) {
        Appointment appointment = owned(id, est);
        if (appointment.getStatus() != AppointmentStatus.CONFIRMED) {
            throw new StateConflictException("Somente confirmados podem receber falta.");
        }
        appointment.setStatus(AppointmentStatus.NO_SHOW);
        appointment.getCustomer().addNoShow();
        recordAudit(appointment, user, "NO_SHOW", "Falta registrada no painel");
    }

    /**
     * Expira pendências por início passado ou pelo tempo configurado, liberando o horário.
     */
    @Transactional
    public void expire(Long est) {
        appointments.lockEstablishmentSchedule(est);
        expireLocked(est, settingsService.forEstablishmentId(est));
    }

    @Transactional
    public void expire(Long est, EstablishmentSettings settings) {
        appointments.lockEstablishmentSchedule(est);
        expireLocked(est, settings);
    }

    private void expireLocked(Long est, EstablishmentSettings settings) {
        expireLocked(est, settings, LocalDateTime.now(clock));
    }

    private void expireLocked(Long est, EstablishmentSettings settings, LocalDateTime now) {
        List<Appointment> expired = new ArrayList<>();
        expired.addAll(appointments.findByEstablishmentIdAndStatusAndStartAtLessThanEqual(est, AppointmentStatus.PENDING_APPROVAL, now));
        expired.addAll(appointments.findByEstablishmentIdAndStatusAndCreatedAtBefore(est, AppointmentStatus.PENDING_APPROVAL, now.minusMinutes(settings.getPendingExpirationMinutes())));
        List<Appointment> distinctExpired = expired.stream().distinct().toList();
        distinctExpired.forEach(appointment -> {
            appointment.setStatus(AppointmentStatus.EXPIRED);
            appointment.setCancellationReason("Reserva pendente expirou automaticamente");
        });
        if (!distinctExpired.isEmpty()) {
            appointments.flush();
        }
    }

    @Transactional
    public TimeBlock createTimeBlock(Establishment establishment, Long professionalId, String title, String reason,
            LocalDateTime start, LocalDateTime end) {
        if (!end.isAfter(start)) {
            throw new InvalidRequestException("Verifique os horários do bloqueio e tente novamente.");
        }
        Long est = establishment.getId();
        appointments.lockEstablishmentSchedule(est);
        TimeBlock block = new TimeBlock();
        block.setEstablishment(establishment);
        if (professionalId != null) {
            block.setProfessional(professionals.findByIdAndEstablishmentId(professionalId, est)
                    .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado para este estabelecimento.")));
        }
        ensureNoBookingUnderBlock(est, professionalId, start, end);
        block.setTitle(title.trim());
        block.setReason(reason);
        block.setStartAt(start);
        block.setEndAt(end);
        return blocks.save(block);
    }

    @Transactional
    public boolean toggleTimeBlock(Long id, Long est) {
        appointments.lockEstablishmentSchedule(est);
        TimeBlock block = blocks.findByIdAndEstablishmentId(id, est)
                .orElseThrow(() -> new ResourceNotFoundException("Bloqueio não encontrado para este estabelecimento."));
        if (!block.isActive()) {
            Long professionalId = block.getProfessional() == null ? null : block.getProfessional().getId();
            ensureNoBookingUnderBlock(est, professionalId, block.getStartAt(), block.getEndAt());
        }
        block.setActive(!block.isActive());
        return block.isActive();
    }

    private void ensureNoBookingUnderBlock(Long est, Long professionalId, LocalDateTime start, LocalDateTime end) {
        LocalDateTime now = LocalDateTime.now(clock);
        EstablishmentSettings settings = settingsService.forEstablishmentId(est);
        // Make expiry durable with the block; later increases to pending duration must not revive these rows.
        expireLocked(est, settings, now);
        if (appointments.existsBlockingOverlapForBlock(est, professionalId, start, end,
                AppointmentRules.blockingStatuses())) {
            throw new StateConflictException("Já existe um agendamento nesse intervalo. Escolha outro horário para o bloqueio.");
        }
    }

    private Appointment owned(Long id, Long est) {
        return appointments.findByIdAndEstablishmentId(id, est)
                .orElseThrow(() -> new ResourceNotFoundException("Agendamento não encontrado para este estabelecimento."));
    }

    private BookingTarget bookingTarget(Long est, Long serviceId, Long professionalId) {
        ServiceItem serviceItem = services.findByIdAndEstablishmentId(serviceId, est)
                .filter(ServiceItem::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Serviço indisponível."));
        Professional professional = professionals.findByIdAndEstablishmentId(professionalId, est)
                .filter(Professional::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional indisponível."));
        if (!professional.performs(serviceItem) && !professionals.existsActiveQualified(est, professionalId, serviceId)) {
            throw new ResourceNotFoundException("Profissional indisponível para o serviço escolhido.");
        }
        return new BookingTarget(serviceItem, professional);
    }

    private void validateSubmittedSlot(Long est, Professional professional, ServiceItem serviceItem, LocalDateTime start, LocalDateTime end) {
        SlotReason reason = slotReason(est, professional, serviceItem, start, end);
        if (reason != SlotReason.AVAILABLE) {
            throw new InvalidRequestException("Esse horário não está disponível para este serviço.");
        }
    }

    private SlotReason slotReason(Long est, Professional professional, ServiceItem serviceItem, LocalDateTime start, LocalDateTime end) {
        if (!professional.isActive() || !professional.performs(serviceItem) && !professionals.existsActiveQualified(est, professional.getId(), serviceItem.getId())) {
            return SlotReason.PROFESSIONAL_UNAVAILABLE;
        }
        var dailyHours = businessHours.hours(est, start.toLocalDate()).orElse(null);
        if (dailyHours == null || !dailyHours.isOpen()) {
            return SlotReason.CLOSED;
        }
        if (!businessHours.fits(dailyHours, start, end)) {
            return SlotReason.DOES_NOT_FIT;
        }
        if (!start.isAfter(LocalDateTime.now(clock).minusMinutes(1))) {
            return SlotReason.PAST;
        }
        if (blocks.existsOverlap(est, professional.getId(), start, end)) {
            return SlotReason.BLOCKED;
        }
        if (appointments.existsBlockingOverlap(est, professional.getId(), start, end, AppointmentRules.blockingStatuses(), null)) {
            return SlotReason.CONFLICT;
        }
        return SlotReason.AVAILABLE;
    }

    private String suggestionFor(Long est, ServiceItem serviceItem, Professional professional, LocalDateTime start, SlotReason reason) {
        if (reason != SlotReason.CONFLICT && reason != SlotReason.DOES_NOT_FIT) {
            return null;
        }
        List<String> suggestions = new ArrayList<>();
        List<String> nextTimes = new ArrayList<>();
        var dailyHours = businessHours.hours(est, start.toLocalDate()).orElse(null);
        List<LocalTime> dailyStarts = businessHours.starts(dailyHours);
        for (LocalTime next : dailyStarts.stream().filter(t -> t.isAfter(start.toLocalTime())).toList()) {
            if (nextTimes.size() >= 3) break;
            LocalDateTime candidateStart = LocalDateTime.of(start.toLocalDate(), next);
            LocalDateTime candidateEnd = candidateStart.plusMinutes(serviceItem.getDurationMinutes());
            if (slotReason(est, professional, serviceItem, candidateStart, candidateEnd) == SlotReason.AVAILABLE) {
                nextTimes.add(next.toString());
            }
        }
        if (!nextTimes.isEmpty()) {
            suggestions.add("Tente " + String.join(", ", nextTimes) + " com " + professional.getName() + ".");
        }

        List<String> otherProfessionals = professionals.findActiveQualified(est, serviceItem.getId()).stream()
                .filter(candidate -> !candidate.getId().equals(professional.getId()))
                .filter(candidate -> slotReason(est, candidate, serviceItem, start, start.plusMinutes(serviceItem.getDurationMinutes())) == SlotReason.AVAILABLE)
                .limit(2)
                .map(Professional::getName)
                .toList();
        if (!otherProfessionals.isEmpty()) {
            suggestions.add("Também há outro profissional disponível nesse horário: " + String.join(", ", otherProfessionals) + ".");
        }
        if (suggestions.isEmpty()) {
            return "Não encontramos outro horário próximo neste dia.";
        }
        return String.join(" ", suggestions);
    }

    private void noConflict(Long est, Long prof, LocalDateTime start, LocalDateTime end, Long ignore) {
        if (blocks.existsOverlap(est, prof, start, end)) {
            throw new StateConflictException("Esse horário foi bloqueado pelo estabelecimento.");
        }
        if (appointments.existsBlockingOverlap(est, prof, start, end, AppointmentRules.blockingStatuses(), ignore)) {
            throw new StateConflictException("Esse horário não está mais disponível.");
        }
    }

    private String normalizePhone(String phone) {
        try {
            return PhoneNormalizer.normalize(phone);
        } catch (IllegalArgumentException exception) {
            throw new InvalidRequestException("O WhatsApp informado parece inválido.", exception);
        }
    }

    private void recordAudit(Appointment appointment, AppUser user, String action, String details) {
        if (user != null) {
            audit.record(appointment, user, action, details);
        }
    }

    private String manualAuditDetails(boolean reusedCustomer, Customer customer) {
        List<String> details = new ArrayList<>();
        details.add(reusedCustomer ? "Cliente reutilizado" : "Cliente criado");
        if (customer.isBlocked()) {
            details.add("cliente bloqueado confirmado pelo dono");
        }
        if (customer.getNoShowCount() >= 2) {
            details.add("cliente com histórico de faltas");
        }
        return String.join("; ", details);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean requiresApproval(boolean isNew, Customer customer, ServiceItem serviceItem, EstablishmentSettings settings) {
        return settings.isProtectedBookingEnabled()
                || (isNew && settings.isNewClientRequiresApproval())
                || customer.getNoShowCount() >= settings.getNoShowCountForManualApproval()
                || serviceItem.getDurationMinutes() > settings.getLongServiceManualApprovalMinutes();
    }

    private boolean isExpiredPending(Appointment appointment, EstablishmentSettings settings, LocalDateTime now) {
        return !appointment.getStartAt().isAfter(now)
                || appointment.getCreatedAt().plusMinutes(settings.getPendingExpirationMinutes()).isBefore(now);
    }

    private Appointment saveBooking(Appointment appointment) {
        try {
            return appointments.saveAndFlush(appointment);
        } catch (DataIntegrityViolationException ex) {
            if (isOverlapViolation(ex)) {
                throw new BookingConflictException(ex);
            }
            throw ex;
        }
    }

    private void initializeBookingTimestamps(Appointment appointment) {
        LocalDateTime now = LocalDateTime.now(clock);
        appointment.setCreatedAt(now);
        appointment.setUpdatedAt(now);
    }

    private boolean isOverlapViolation(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sqlException
                    && "23P01".equals(sqlException.getSQLState())) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && message.contains(OVERLAP_CONSTRAINT)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String newPublicToken() {
        for (int i = 0; i < 10; i++) {
            byte[] bytes = new byte[18];
            TOKEN_RANDOM.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            if (!appointments.existsByPublicToken(token)) {
                return token;
            }
        }
        throw new IllegalStateException("Não foi possível gerar um identificador seguro para o agendamento.");
    }
}
