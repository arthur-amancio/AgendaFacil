package br.com.agendafacilpro.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.repo.AppointmentRepo;

@Service
public class DailyAgendaService {
    private final AppointmentRepo repository;
    private final AppointmentService appointments;

    public DailyAgendaService(AppointmentRepo repository, AppointmentService appointments) {
        this.repository = repository;
        this.appointments = appointments;
    }

    public record Row(Long id, String customerName, String serviceName, String professionalName,
                      LocalDateTime startAt, LocalDateTime endAt, AppointmentStatus status) {
    }

    public record Detail(Row row, String phone, String whatsappUrl, String internalNote) {
    }

    @Transactional
    public List<Row> day(Long establishmentId, LocalDate date) {
        appointments.expire(establishmentId);
        return repository.findAgenda(establishmentId, date.atStartOfDay(), date.plusDays(1).atStartOfDay(), null, null)
                .stream().map(DailyAgendaService::row).toList();
    }

    @Transactional
    public Detail detail(Long establishmentId, Long id) {
        appointments.expire(establishmentId);
        Appointment a = repository.findByIdAndEstablishmentId(id, establishmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Agendamento não encontrado para este estabelecimento."));
        String phone = a.getCustomer().getPhoneNormalized();
        String whatsappUrl = phone != null && phone.matches("[0-9]{10,11}") ? "https://wa.me/55" + phone : null;
        return new Detail(row(a), phone, whatsappUrl, a.getInternalNote());
    }

    private static Row row(Appointment a) {
        return new Row(a.getId(), a.getDisplayAttendeeName(), a.getServiceItem().getName(),
                a.getProfessional().getName(), a.getStartAt(), a.getEndAt(), a.getStatus());
    }
}
