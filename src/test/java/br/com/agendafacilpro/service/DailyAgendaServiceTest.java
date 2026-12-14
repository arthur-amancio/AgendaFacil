package br.com.agendafacilpro.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.domain.Customer;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.repo.AppointmentRepo;

class DailyAgendaServiceTest {
    private static final LocalDate DATE = LocalDate.of(2030, 1, 7);
    private final AppointmentRepo repository = mock(AppointmentRepo.class);
    private final AppointmentService appointments = mock(AppointmentService.class);
    private final DailyAgendaService service = new DailyAgendaService(repository, appointments);

    @Test
    void dayReturnsEveryRowForTheScopedDateWithoutContactData() {
        List<Appointment> records = LongStream.rangeClosed(1L, 8L).mapToObj(this::appointment).toList();
        when(repository.findAgenda(7L, DATE.atStartOfDay(), DATE.plusDays(1).atStartOfDay(), null, null))
                .thenReturn(records);

        List<DailyAgendaService.Row> rows = service.day(7L, DATE);

        assertThat(rows).extracting(DailyAgendaService.Row::id).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
        assertThat(rows.get(0).customerName()).isEqualTo("Pessoa atendida 1");
        assertThat(rows.toString()).doesNotContain("11912345678", "Observação interna", "Cliente 1");
        verify(appointments).expire(7L);
    }

    @Test
    void detailLooksUpWithinEstablishmentBeforeReturningContact() {
        when(repository.findByIdAndEstablishmentId(15L, 7L)).thenReturn(Optional.of(appointment(15L)));
        when(repository.findByIdAndEstablishmentId(15L, 8L)).thenReturn(Optional.empty());

        assertThat(service.detail(7L, 15L).phone()).isEqualTo("11912345678");
        assertThatThrownBy(() -> service.detail(8L, 15L)).isInstanceOf(ResourceNotFoundException.class);
    }

    private Appointment appointment(long id) {
        Customer customer = new Customer();
        customer.setName("Cliente " + id);
        customer.setPhoneNormalized("11912345678");
        ServiceItem serviceItem = new ServiceItem();
        serviceItem.setName("Corte");
        Professional professional = new Professional();
        professional.setName("Profissional");
        Appointment appointment = new Appointment();
        appointment.setId(id);
        appointment.setCustomer(customer);
        appointment.setAttendeeName("Pessoa atendida " + id);
        appointment.setServiceItem(serviceItem);
        appointment.setProfessional(professional);
        appointment.setStartAt(DATE.atTime(9, 0).plusMinutes(id * 30));
        appointment.setEndAt(appointment.getStartAt().plusMinutes(30));
        appointment.setStatus(AppointmentStatus.CONFIRMED);
        appointment.setInternalNote("Observação interna");
        return appointment;
    }
}
