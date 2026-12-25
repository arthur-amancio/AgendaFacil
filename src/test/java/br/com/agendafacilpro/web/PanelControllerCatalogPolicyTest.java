package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Clock;
import java.time.ZoneId;
import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import br.com.agendafacilpro.domain.AppUser;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.repo.CustomerRepo;
import br.com.agendafacilpro.repo.ProfessionalRepo;
import br.com.agendafacilpro.repo.ServiceItemRepo;
import br.com.agendafacilpro.repo.TimeBlockRepo;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.BookingConflictException;
import br.com.agendafacilpro.service.BusinessHoursService;
import br.com.agendafacilpro.service.CurrentUserService;
import br.com.agendafacilpro.service.DashboardService;
import br.com.agendafacilpro.service.EstablishmentSettingsService;
import br.com.agendafacilpro.service.ManualAppointmentRequest;
import br.com.agendafacilpro.web.form.WeeklyBusinessHoursForm;

class PanelControllerCatalogPolicyTest {

    private final FakeCurrentUserService current = new FakeCurrentUserService();
    private final Clock clock = Clock.system(ZoneId.of("America/Sao_Paulo"));
    private final DashboardService dashboard = new DashboardService(null, null, clock);
    private final FakeAppointmentService appointments = new FakeAppointmentService();
    private final ServiceItemRepo services = mock(ServiceItemRepo.class);
    private final ProfessionalRepo professionals = mock(ProfessionalRepo.class);
    private final TimeBlockRepo blocks = mock(TimeBlockRepo.class);
    private final CustomerRepo customers = mock(CustomerRepo.class);
    private final EstablishmentSettingsService settings = new EstablishmentSettingsService(null);
    private final BusinessHoursService businessHours = mock(BusinessHoursService.class);
    private final PanelController controller = new PanelController(current, dashboard, appointments, services, professionals, blocks, customers, settings, businessHours, clock);

    private Establishment establishment;

    @BeforeEach
    void setUp() {
        establishment = new Establishment();
        establishment.setId(1L);
        establishment.setName("AgendaFácil Demo");
        AppUser user = new AppUser();
        user.setEstablishment(establishment);
        current.user = user;
    }

    @Test
    void serviceWithoutHistoryCanBeDeleted() {
        ServiceItem service = service();
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        appointments.serviceCount = 0L;
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.deleteService(2L, redirect);

        assertThat(route).isEqualTo("redirect:/panel/services");
        verify(services).delete(service);
    }

    @Test
    void weekNavigationUsesSelectedStartAndPreservesFilters() {
        LocalDate filterStart = LocalDate.of(2030, 1, 1);
        LocalDate filterEnd = LocalDate.of(2030, 1, 3);
        LocalDate calendarStart = LocalDate.of(2030, 1, 8);
        LocalDate selected = LocalDate.of(2030, 1, 10);
        ExtendedModelMap model = new ExtendedModelMap();

        DashboardService fakeDashboard = mock(DashboardService.class);
        when(fakeDashboard.data(org.mockito.ArgumentMatchers.eq(1L), any(DashboardService.Filter.class), org.mockito.ArgumentMatchers.eq(calendarStart)))
                .thenReturn(new DashboardService.Data(java.util.List.of(), java.util.List.of(), java.util.List.of(),
                        java.util.List.of(), java.util.List.of(), java.util.List.of()));
        PanelController panel = new PanelController(current, fakeDashboard, appointments, services, professionals,
                blocks, customers, settings, businessHours, clock);
        String view = panel.agenda(filterStart, filterEnd, 7L,
                br.com.agendafacilpro.domain.AppointmentStatus.PENDING_APPROVAL, calendarStart, selected, model);

        assertThat(view).isEqualTo("panel/agenda");
        assertThat(model.get("weekStart")).isEqualTo(calendarStart);
        assertThat(model.get("selectedDate")).isEqualTo(selected);
        assertThat(model.get("next7Date")).isEqualTo(calendarStart.plusDays(6));
        assertThat(model.get("previousWeekStart")).isEqualTo(calendarStart.minusWeeks(1));
        assertThat(model.get("nextWeekStart")).isEqualTo(calendarStart.plusWeeks(1));
        assertThat(((DashboardService.Filter) model.get("filter")).startDate()).isEqualTo(filterStart);
        assertThat(((DashboardService.Filter) model.get("filter")).endDate()).isEqualTo(filterEnd);
        assertThat(((DashboardService.Filter) model.get("filter")).professionalId()).isEqualTo(7L);
        assertThat(((DashboardService.Filter) model.get("filter")).status())
                .isEqualTo(br.com.agendafacilpro.domain.AppointmentStatus.PENDING_APPROVAL);
    }

    @Test
    void weeklyHoursUpdateUsesAuthenticatedEstablishment() {
        WeeklyBusinessHoursForm form = new WeeklyBusinessHoursForm();
        form.setHours(Arrays.stream(DayOfWeek.values()).map(day -> {
            WeeklyBusinessHoursForm.DayHours hours = new WeeklyBusinessHoursForm.DayHours();
            hours.setDayOfWeek(day);
            hours.setOpen(false);
            return hours;
        }).toList());

        String route = controller.businessHours(form, new RedirectAttributesModelMap());

        assertThat(route).isEqualTo("redirect:/panel/settings");
        verify(businessHours).update(org.mockito.ArgumentMatchers.same(establishment), any());
    }

    @Test
    void serviceWithHistoryIsArchivedInsteadOfDeleted() {
        ServiceItem service = service();
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        appointments.serviceCount = 1L;
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        controller.deleteService(2L, redirect);

        assertThat(service.isActive()).isFalse();
        verify(services).save(service);
        assertThat(redirect.getFlashAttributes()).containsKey("error");
    }

    @Test
    void establishmentCannotDeleteServiceFromAnotherEstablishment() {
        when(services.findByIdAndEstablishmentId(99L, 1L)).thenReturn(Optional.empty());
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.deleteService(99L, redirect);

        assertThat(route).isEqualTo("redirect:/panel/services");
        verify(services, never()).delete(any(ServiceItem.class));
        assertThat(redirect.getFlashAttributes().get("error"))
                .isEqualTo("Serviço não encontrado para este estabelecimento.");
    }

    @Test
    void professionalWithoutHistoryCanBeDeleted() {
        Professional professional = professional();
        when(professionals.findByIdAndEstablishmentId(3L, 1L)).thenReturn(Optional.of(professional));
        appointments.professionalCount = 0L;
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.deleteProfessional(3L, redirect);

        assertThat(route).isEqualTo("redirect:/panel/professionals");
        verify(professionals).delete(professional);
    }

    @Test
    void professionalWithHistoryIsArchivedInsteadOfDeleted() {
        Professional professional = professional();
        when(professionals.findByIdAndEstablishmentId(3L, 1L)).thenReturn(Optional.of(professional));
        appointments.professionalCount = 1L;
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        controller.deleteProfessional(3L, redirect);

        assertThat(professional.isActive()).isFalse();
        verify(professionals).save(professional);
        assertThat(redirect.getFlashAttributes()).containsKey("error");
    }

    @Test
    void establishmentCannotDeleteProfessionalFromAnotherEstablishment() {
        when(professionals.findByIdAndEstablishmentId(99L, 1L)).thenReturn(Optional.empty());
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.deleteProfessional(99L, redirect);

        assertThat(route).isEqualTo("redirect:/panel/professionals");
        verify(professionals, never()).delete(any(Professional.class));
        assertThat(redirect.getFlashAttributes().get("error"))
                .isEqualTo("Profissional não encontrado para este estabelecimento.");
    }

    @Test
    void concurrentDatabaseConflictReturnsHumanMessageToPanel() {
        appointments.conflictOnCreate = true;
        ManualAppointmentRequest request = new ManualAppointmentRequest(
                "Ana Cliente",
                "(17) 98888-7777",
                2L,
                3L,
                LocalDate.now().plusDays(1),
                LocalTime.of(9, 0),
                null,
                false
        );
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.manual(
                request,
                new BeanPropertyBindingResult(request, "manualAppointmentRequest"),
                null,
                new ExtendedModelMap(),
                redirect
        );

        assertThat(route).isEqualTo("redirect:/panel/appointments");
        assertThat(redirect.getFlashAttributes().get("error")).isEqualTo(BookingConflictException.MESSAGE);
    }

    @Test
    void dayManualFormReturnsToTheSubmittedDayAfterSaving() {
        LocalDate date = LocalDate.of(2030, 1, 7);
        ManualAppointmentRequest request = new ManualAppointmentRequest(
                "Ana Cliente", "(17) 98888-7777", 2L, 3L, date, LocalTime.of(9, 0), null, false
        );
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.manual(request,
                new BeanPropertyBindingResult(request, "manualAppointmentRequest"), date.minusDays(1),
                new ExtendedModelMap(), redirect);

        assertThat(route).isEqualTo("redirect:/panel");
        assertThat(redirect).containsEntry("date", "2030-01-07");
        assertThat(redirect.getFlashAttributes()).containsKey("success");
    }

    @Test
    void dayManualConflictKeepsInputOnlyInTheResponseModel() {
        appointments.conflictOnCreate = true;
        LocalDate date = LocalDate.of(2030, 1, 7);
        ManualAppointmentRequest request = new ManualAppointmentRequest(
                "Ana Cliente", "(17) 98888-7777", 2L, 3L, date, LocalTime.of(9, 5), "Uma nota", true
        );
        ExtendedModelMap model = new ExtendedModelMap();
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String route = controller.manual(request,
                new BeanPropertyBindingResult(request, "manualAppointmentRequest"), date.minusDays(1), model, redirect);

        assertThat(route).isEqualTo("panel/manual-appointment");
        assertThat(model).containsEntry("manualRequest", request)
                .containsEntry("selectedDate", date.minusDays(1))
                .containsEntry("error", BookingConflictException.MESSAGE);
        assertThat(redirect).isEmpty();
        assertThat(redirect.getFlashAttributes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void manualHttpFormTreatsOmittedOverrideAsFalseButKeepsExplicitOptIn(boolean override) throws Exception {
        var submission = post("/panel/appointments/manual")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .formField("customerName", "Ana Cliente")
                .formField("customerPhone", "(17) 98888-7777")
                .formField("serviceId", "2")
                .formField("professionalId", "3")
                .formField("date", "2030-01-07")
                .formField("time", "09:00")
                .formField("returnDate", "2030-01-07");
        if (override) {
            submission.formField("forceBlockedCustomer", "true");
        }

        MockMvcBuilders.standaloneSetup(controller).build().perform(submission)
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel?date=2030-01-07"));

        assertThat(appointments.lastManualRequest.forceBlockedCustomer()).isEqualTo(override);
    }

    @Test
    void actualNewServiceFormWithoutActiveFieldCreatesActiveService() throws Exception {
        var saved = new java.util.concurrent.atomic.AtomicReference<ServiceItem>();
        when(services.save(any(ServiceItem.class))).thenAnswer(invocation -> {
            ServiceItem value = invocation.getArgument(0);
            saved.set(value);
            return value;
        });

        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/services")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Serviço novo")
                        .formField("durationMinutes", "30"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/services"));

        assertThat(saved.get()).isNotNull();
        assertThat(saved.get().isActive()).isTrue();
    }

    @Test
    void editingServiceWithoutActiveFieldArchivesIt() throws Exception {
        ServiceItem service = service();
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        when(services.save(any(ServiceItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/services/2")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Atendimento Completo")
                        .formField("durationMinutes", "60"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/services"));

        assertThat(service.isActive()).isFalse();
    }

    @Test
    void editingProfessionalWithoutActiveFieldArchivesIt() throws Exception {
        Professional professional = professional();
        ServiceItem service = service();
        when(professionals.findByIdAndEstablishmentId(3L, 1L)).thenReturn(Optional.of(professional));
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        when(professionals.save(any(Professional.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/professionals/3")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Profissional 1")
                        .formField("serviceIds", "2"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/professionals"));

        assertThat(professional.isActive()).isFalse();
        verify(professionals).save(professional);
    }

    @Test
    void editingProfessionalWithActiveFieldKeepsItActive() throws Exception {
        Professional professional = professional();
        ServiceItem service = service();
        when(professionals.findByIdAndEstablishmentId(3L, 1L)).thenReturn(Optional.of(professional));
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        when(professionals.save(any(Professional.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/professionals/3")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Profissional 1")
                        .formField("serviceIds", "2")
                        .formField("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/professionals"));

        assertThat(professional.isActive()).isTrue();
        verify(professionals).save(professional);
    }

    @Test
    void newProfessionalFormWithoutActiveFieldCreatesActiveProfessional() throws Exception {
        var saved = new java.util.concurrent.atomic.AtomicReference<Professional>();
        ServiceItem service = service();
        when(services.findByIdAndEstablishmentId(2L, 1L)).thenReturn(Optional.of(service));
        when(professionals.save(any(Professional.class))).thenAnswer(invocation -> {
            Professional value = invocation.getArgument(0);
            saved.set(value);
            return value;
        });

        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/professionals")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Profissional novo")
                        .formField("serviceIds", "2"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/professionals"));

        assertThat(saved.get()).isNotNull();
        assertThat(saved.get().isActive()).isTrue();
    }

    @Test
    void invalidActiveValueStillFailsBinding() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/panel/services")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("name", "Serviço novo")
                        .formField("durationMinutes", "30")
                        .formField("active", "not-a-boolean"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/panel/services"));

        verify(services, never()).save(any(ServiceItem.class));
    }

    private ServiceItem service() {
        ServiceItem service = new ServiceItem();
        service.setId(2L);
        service.setEstablishment(establishment);
        service.setName("Atendimento Completo");
        service.setDurationMinutes(60);
        service.setActive(true);
        return service;
    }

    private Professional professional() {
        Professional professional = new Professional();
        professional.setId(3L);
        professional.setEstablishment(establishment);
        professional.setName("Profissional 1");
        professional.setActive(true);
        return professional;
    }

    private static class FakeCurrentUserService extends CurrentUserService {
        private AppUser user;

        FakeCurrentUserService() {
            super(null);
        }

        @Override
        public AppUser user() {
            return user;
        }

        @Override
        public Long establishmentId() {
            return user.getEstablishment().getId();
        }
    }

    private static class FakeAppointmentService extends AppointmentService {
        private long serviceCount;
        private long professionalCount;
        private boolean conflictOnCreate;
        private ManualAppointmentRequest lastManualRequest;

        FakeAppointmentService() {
            super(null, null, null, null, null, null, null, null, null, null, null, null);
        }

        @Override
        public long countAppointmentsForService(Long establishmentId, Long serviceId) {
            return serviceCount;
        }

        @Override
        public long countAppointmentsForProfessional(Long establishmentId, Long professionalId) {
            return professionalCount;
        }

        @Override
        public br.com.agendafacilpro.domain.Appointment createManual(
                Establishment establishment,
                AppUser user,
                ManualAppointmentRequest request
        ) {
            lastManualRequest = request;
            if (conflictOnCreate) {
                throw new BookingConflictException(new IllegalStateException("simulated database conflict"));
            }
            return new br.com.agendafacilpro.domain.Appointment();
        }
    }
}
