package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import br.com.agendafacilpro.domain.AppUser;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.AppointmentService.Slot;
import br.com.agendafacilpro.service.AppointmentService.SlotReason;
import br.com.agendafacilpro.service.CatalogService;
import br.com.agendafacilpro.service.CurrentUserService;

class PanelCopySlotsControllerTest {

    private static final Long ESTABLISHMENT_ID = 7L;
    private static final Long SERVICE_ID = 21L;
    private static final Long PROFESSIONAL_ID = 31L;
    private static final LocalDate DATE = LocalDate.of(2026, 12, 18);
    private final CurrentUserService current = mock(CurrentUserService.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final AppointmentService appointments = mock(AppointmentService.class);
    private final ExtendedModelMap model = new ExtendedModelMap();

    private PanelCopySlotsController controller;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-18T15:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        controller = new PanelCopySlotsController(current, catalog, appointments, clock);

        Establishment establishment = new Establishment();
        establishment.setId(ESTABLISHMENT_ID);
        AppUser user = new AppUser();
        user.setEstablishment(establishment);
        when(current.user()).thenReturn(user);

        ServiceItem service = new ServiceItem();
        service.setId(SERVICE_ID);
        service.setName("corte");
        when(catalog.services(ESTABLISHMENT_ID)).thenReturn(List.of(service));
    }

    private void withOneQualifiedProfessional() {
        Professional professional = new Professional();
        professional.setId(PROFESSIONAL_ID);
        professional.setName("Profissional teste");
        when(catalog.professionalsForService(ESTABLISHMENT_ID, SERVICE_ID))
                .thenReturn(List.of(professional));
    }

    @Test
    void usesExistingAvailabilityAndOffersOnlyAvailableSlotTimes() {
        withOneQualifiedProfessional();
        LocalTime available = LocalTime.of(10, 30);
        when(appointments.slots(ESTABLISHMENT_ID, SERVICE_ID, PROFESSIONAL_ID, DATE))
                .thenReturn(List.of(
                        new Slot(LocalTime.of(10, 0), LocalTime.of(10, 30), false,
                                SlotReason.CONFLICT, "Indisponível", "Não copiar sugestões"),
                        new Slot(available, LocalTime.of(11, 0), true,
                                SlotReason.AVAILABLE, "Disponível", null)));

        assertThat(controller.copySlots(DATE, SERVICE_ID, null, model)).isEqualTo("panel/copy-slots");

        assertThat(model.get("slots"))
                .isEqualTo(List.of(new PanelCopySlotsController.SlotOption(available, "10h30")));
        assertThat(model.get("messageDate")).isEqualTo("sexta-feira, 18/12/2026");
    }

    @Test
    void refusesServiceOutsideTheAuthenticatedEstablishmentBeforeQueryingAvailability() {
        controller.copySlots(DATE, 99L, PROFESSIONAL_ID, model);

        assertThat(model.get("error")).isEqualTo("Escolha um serviço ativo deste estabelecimento.");
        assertThat(model).doesNotContainKey("slots");
        verifyNoInteractions(appointments);
    }

    @Test
    void refusesProfessionalNotQualifiedForTheScopedService() {
        withOneQualifiedProfessional();
        controller.copySlots(DATE, SERVICE_ID, 55L, model);

        assertThat(model.get("error")).isEqualTo("Escolha um profissional ativo que realize esse serviço.");
        assertThat(model).doesNotContainKey("slots");
        verifyNoInteractions(appointments);
    }

    @Test
    void keepsAnEmptyDayEmptyInsteadOfOfferingBlockedSelections() {
        withOneQualifiedProfessional();
        when(appointments.slots(ESTABLISHMENT_ID, SERVICE_ID, PROFESSIONAL_ID, DATE))
                .thenReturn(List.of(
                        new Slot(LocalTime.of(10, 0), LocalTime.of(10, 30), false,
                                SlotReason.BLOCKED, "Bloqueado", null)));

        controller.copySlots(DATE, SERVICE_ID, PROFESSIONAL_ID, model);

        assertThat(model.get("slots")).isEqualTo(List.of());
    }
}
