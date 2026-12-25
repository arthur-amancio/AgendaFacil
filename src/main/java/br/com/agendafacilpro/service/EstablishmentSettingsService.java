package br.com.agendafacilpro.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.EstablishmentSettings;
import br.com.agendafacilpro.repo.EstablishmentSettingsRepo;

@Service
public class EstablishmentSettingsService {

    private final EstablishmentSettingsRepo settingsRepo;

    public EstablishmentSettingsService(EstablishmentSettingsRepo settingsRepo) {
        this.settingsRepo = settingsRepo;
    }

    @Transactional
    public EstablishmentSettings forEstablishment(Establishment establishment) {
        return settingsRepo.findByEstablishmentId(establishment.getId())
                .orElseGet(() -> settingsRepo.save(EstablishmentSettings.defaultsFor(establishment)));
    }

    // Called after the schedule lock. Hold the policy through the booking commit.
    EstablishmentSettings lockForBooking(Long establishmentId) {
        return settingsRepo.lockForBooking(establishmentId).orElse(null);
    }

    @Transactional(readOnly = true)
    public EstablishmentSettings forEstablishmentId(Long establishmentId) {
        return settingsRepo.findByEstablishmentId(establishmentId)
                .orElseGet(() -> {
                    Establishment establishment = new Establishment();
                    establishment.setId(establishmentId);
                    return EstablishmentSettings.defaultsFor(establishment);
                });
    }

    @Transactional
    public EstablishmentSettings update(Establishment establishment, EstablishmentSettingsForm form) {
        if (form.protectedBookingEnabled() && (form.pendingMinutesPerProfessionalDay() == null
                || form.pendingMinutesPerProfessionalDay() < 1 || form.pendingMinutesPerProfessionalDay() > 1440)) {
            throw new InvalidRequestException("Informe o limite diário em minutos antes de ativar o modo protegido.");
        }
        if (form.attemptBudgetEnabled() && (form.sessionLimit() == null || form.tenantLimit() == null
                || form.budgetMinutes() == null || form.sessionLimit() < 1 || form.sessionLimit() > form.tenantLimit()
                || form.tenantLimit() > 200 || form.budgetMinutes() < 1 || form.budgetMinutes() > 60)) {
            throw new InvalidRequestException("Informe os três valores. O limite por sessão deve caber no total da loja.");
        }
        EstablishmentSettings settings = forEstablishment(establishment);
        settings.configureBudget(form.attemptBudgetEnabled(), form.sessionLimit(), form.tenantLimit(), form.budgetMinutes());
        settings.setNewClientRequiresApproval(form.newClientRequiresApproval());
        settings.setPendingExpirationMinutes(clamp(form.pendingExpirationMinutes(), 5, 1440));
        settings.setMaxFutureAppointmentsPerPhone(clamp(form.maxFutureAppointmentsPerPhone(), 1, 20));
        settings.setMaxAttemptsPerPhoneHour(clamp(form.maxAttemptsPerPhoneHour(), 1, 50));
        settings.setMaxAttemptsPerIpHour(clamp(form.maxAttemptsPerIpHour(), 1, 200));
        settings.setNoShowCountForManualApproval(clamp(form.noShowCountForManualApproval(), 1, 20));
        settings.setNoShowCountForBlock(clamp(form.noShowCountForBlock(), 1, 20));
        settings.setMinHoursBeforeClientCancel(clamp(form.minHoursBeforeClientCancel(), 0, 168));
        settings.setLongServiceManualApprovalMinutes(clamp(form.longServiceManualApprovalMinutes(), 15, 480));
        settings.setShowPricesOnPublicPage(form.showPricesOnPublicPage());
        settings.setProtectedBookingEnabled(form.protectedBookingEnabled());
        settings.setPendingMinutesPerProfessionalDay(form.pendingMinutesPerProfessionalDay());
        return settingsRepo.save(settings);
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
