package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Clock;
import java.time.ZoneId;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.EstablishmentSettings;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.BookingConflictException;
import br.com.agendafacilpro.service.CatalogService;
import br.com.agendafacilpro.service.EstablishmentSettingsService;
import br.com.agendafacilpro.web.form.PublicBookingForm;

class PublicBookingControllerFlowTest {

    private final Establishment establishment = establishment();
    private final ServiceItem service = service(establishment);
    private final Professional professional = professional(establishment, service);
    private final FakeCatalogService catalog = new FakeCatalogService(establishment, service, professional);
    private final FakeAppointmentService appointments = new FakeAppointmentService();
    private final PublicBookingController controller = new PublicBookingController(catalog, appointments, new FakeSettingsService(), Clock.system(ZoneId.of("America/Sao_Paulo")));

    @Test
    void singleEligibleProfessionalRedirectsToExistingSlotsRoute() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(get("/agenda/agenda-demo/servicos/2/profissionais"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/agenda/agenda-demo/servicos/2/profissionais/3/horarios"));

        mvc.perform(get("/agenda/agenda-demo/servicos/2/profissionais/3/horarios"))
                .andExpect(status().isOk())
                .andExpect(view().name("public/slots"))
                .andExpect(model().attribute("professional", professional))
                .andExpect(model().attribute("canChooseDifferentProfessional", false));
        assertThat(appointments.created).isZero();
    }

    @Test
    void noEligibleProfessionalStillShowsEmptyChooser() throws Exception {
        catalog.eligible = List.of();

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/agenda/agenda-demo/servicos/2/profissionais"))
                .andExpect(status().isOk())
                .andExpect(view().name("public/professionals"))
                .andExpect(model().attribute("professionals", List.of()));
    }

    @Test
    void multipleEligibleProfessionalsKeepChooserAndSlotsBackLink() throws Exception {
        Professional other = professional(establishment, service);
        other.setId(4L);
        other.setName("Profissional 2");
        catalog.eligible = List.of(professional, other);

        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(get("/agenda/agenda-demo/servicos/2/profissionais"))
                .andExpect(status().isOk())
                .andExpect(view().name("public/professionals"))
                .andExpect(model().attribute("professionals", List.of(professional, other)));

        mvc.perform(get("/agenda/agenda-demo/servicos/2/profissionais/3/horarios"))
                .andExpect(status().isOk())
                .andExpect(view().name("public/slots"))
                .andExpect(model().attribute("canChooseDifferentProfessional", true));
    }

    @Test
    void brazilianDateAcceptsLeapDayAndPreservesIsoRoute() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var request = "/agenda/agenda-demo/servicos/2/profissionais/3/horarios";
        mvc.perform(get(request).param("dateBr", "29/02/2032"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedDate", LocalDate.of(2032, 2, 29)))
                .andExpect(model().attribute("dateInput", "29/02/2032"));
        assertThat(appointments.lastSlotsDate).isEqualTo(LocalDate.of(2032, 2, 29));
        mvc.perform(get(request).param("date", "2032-02-29"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedDate", LocalDate.of(2032, 2, 29)));
    }

    @Test
    void brazilianDateRejectsInvalidDatesAndConflictingParametersWithoutQueryingSlots() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var request = "/agenda/agenda-demo/servicos/2/profissionais/3/horarios";
        for (String invalid : List.of("31/02/2032", "29/02/2031", "7/1/2030", "2030-01-07", "01/01/0000", "", "02/13/2030")) {
            mvc.perform(get(request).param("dateBr", invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(model().attribute("dateError", true))
                    .andExpect(model().attribute("slots", List.of()));
        }
        mvc.perform(get(request).param("dateBr", "01/01/2030").param("date", "2030-01-02"))
                .andExpect(status().isBadRequest());
        assertThat(appointments.lastSlotsDate).isNull();
    }

    @Test
    void phoneDisplayNeverChangesNormalizedIdentity() {
        for (String raw : List.of("17988887777", "1734445555", "5517988887777", "(17) 98888-7777", "+55 17 98888-7777")) {
            String display = PublicBookingController.formatPhoneDisplay(raw);
            assertThat(br.com.agendafacilpro.util.PhoneNormalizer.normalize(display))
                    .isEqualTo(br.com.agendafacilpro.util.PhoneNormalizer.normalize(raw));
        }
        assertThat(PublicBookingController.formatPhoneDisplay("17988887777")).isEqualTo("(17) 98888-7777");
        assertThat(PublicBookingController.formatPhoneDisplay("1734445555")).isEqualTo("(17) 3444-5555");
        assertThat(PublicBookingController.formatPhoneDisplay("5517988887777")).isEqualTo("+55 (17) 98888-7777");
        assertThat(PublicBookingController.formatPhoneDisplay("123")).isEqualTo("123");
    }

    @Test
    void reviewNonceAcceptsEquivalentBrazilianPhoneFormattingButRejectsDifferentIdentity() {
        var session = new MockHttpServletRequest().getSession();
        var instant = Instant.parse("2030-01-07T12:00:00Z");
        var original = bookingForm();
        for (String raw : List.of("17988887777", "1734445555", "5517988887777")) {
            var rawForm = new PublicBookingForm(original.serviceId(), original.professionalId(), original.date(),
                    original.time(), original.customerName(), raw, original.website());
            var formatted = new PublicBookingForm(original.serviceId(), original.professionalId(), original.date(),
                    original.time(), original.customerName(), PublicBookingController.formatPhoneDisplay(raw), original.website());
            String nonce = BookingReviews.issue(session, 1L, rawForm, instant);
            assertThat(BookingReviews.verify(session, nonce, 1L, formatted, instant))
                    .isEqualTo(BookingReviews.verify(session, nonce, 1L, rawForm, instant));
            var wrong = new PublicBookingForm(original.serviceId(), original.professionalId(), original.date(),
                    original.time(), original.customerName(), "17900001111", original.website());
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                    BookingReviews.verify(session, nonce, 1L, wrong, instant))
                    .isInstanceOf(br.com.agendafacilpro.service.InvalidRequestException.class);
        }
    }

    @Test
    void reviewStepDoesNotPersistAppointment() {
        PublicBookingForm form = bookingForm();
        String view = controller.review(
                "agenda-demo",
                form,
                new BeanPropertyBindingResult(form, "bookingForm"),
                new MockHttpServletRequest(), new ExtendedModelMap(),
                new MockHttpServletResponse()
        );

        assertThat(view).isEqualTo("public/confirm");
        assertThat(appointments.validated).isEqualTo(1);
        assertThat(appointments.created).isZero();
    }

    @Test
    void defaultScheduleDateUsesSaoPauloNearUtcMidnight() {
        Clock nearMidnight = Clock.fixed(Instant.parse("2030-01-08T02:30:00Z"), ZoneId.of("America/Sao_Paulo"));
        PublicBookingController timezoneController = new PublicBookingController(catalog, appointments, new FakeSettingsService(), nearMidnight);

        timezoneController.slots("agenda-demo", 2L, 3L, null, new ExtendedModelMap());

        assertThat(appointments.lastSlotsDate).isEqualTo(LocalDate.of(2030, 1, 7));
    }

    @Test
    void editReturnsToFormWithPostedDataWithoutBookingOrRedirect() throws Exception {
        PublicBookingForm form = bookingForm();

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/agenda/agenda-demo/editar")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .formField("serviceId", form.serviceId().toString())
                        .formField("professionalId", form.professionalId().toString())
                        .formField("date", form.date().toString())
                        .formField("time", form.time().toString())
                        .formField("customerName", form.customerName())
                        .formField("customerPhone", form.customerPhone())
                        .formField("website", "preserve-honeypot"))
                .andExpect(status().isOk())
                .andExpect(view().name("public/data"))
                .andExpect(header().doesNotExist("Location"))
                .andExpect(model().attribute("customerName", form.customerName()))
                .andExpect(model().attribute("customerPhone", form.customerPhone()))
                .andExpect(model().attribute("selectedDate", form.date()))
                .andExpect(model().attribute("selectedTime", form.time()))
                .andExpect(model().attribute("website", "preserve-honeypot"))
                .andExpect(model().attribute("currentStep", 5));

        assertThat(appointments.created).isZero();
        assertThat(appointments.validated).isZero();
    }

    private MockHttpServletRequest reviewed(PublicBookingForm form) {
        var request = new MockHttpServletRequest();
        request.setParameter("reviewNonce", BookingReviews.issue(request.getSession(), 1L, form, Instant.now()));
        return request;
    }

    @Test
    void finalConfirmationPersistsAppointment() {
        PublicBookingForm form = bookingForm();
        String view = controller.confirm(
                "agenda-demo",
                form,
                new BeanPropertyBindingResult(form, "bookingForm"),
                reviewed(form),
                new ExtendedModelMap(),
                new MockHttpServletResponse()
        );

        assertThat(view).isEqualTo("redirect:/agenda/agenda-demo/sucesso/public-token-123456789012");
        assertThat(appointments.created).isEqualTo(1);
    }

    @Test
    void concurrentDatabaseConflictReturnsHumanMessageToPublicFlow() {
        appointments.conflictOnCreate = true;
        PublicBookingForm form = bookingForm();
        ExtendedModelMap model = new ExtendedModelMap();
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.confirm(
                "agenda-demo",
                form,
                new BeanPropertyBindingResult(form, "bookingForm"),
                reviewed(form),
                model,
                response
        );

        assertThat(view).isEqualTo("public/data");
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(model.get("error")).isEqualTo(BookingConflictException.MESSAGE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void slotsExposeAtMostThreeDistinctSuggestions() {
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.slots(
                "agenda-demo",
                2L,
                3L,
                LocalDate.now().plusDays(1),
                model
        );

        assertThat(view).isEqualTo("public/slots");
        assertThat((List<String>) model.get("slotSuggestions"))
                .containsExactly(
                        "Tente 10:00 com o mesmo profissional.",
                        "Tente 11:00 com o mesmo profissional.",
                        "Tente outra data."
                );
    }

    private static Establishment establishment() {
        Establishment establishment = new Establishment();
        establishment.setId(1L);
        establishment.setName("AgendaFácil Demo");
        establishment.setSlug("agenda-demo");
        establishment.setWhatsapp("5517999999999");
        return establishment;
    }

    private static PublicBookingForm bookingForm() {
        return new PublicBookingForm(
                2L,
                3L,
                LocalDate.now().plusDays(1),
                LocalTime.of(9, 0),
                "Ana Cliente",
                "(17) 98888-7777",
                ""
        );
    }

    private static ServiceItem service(Establishment establishment) {
        ServiceItem service = new ServiceItem();
        service.setId(2L);
        service.setEstablishment(establishment);
        service.setName("Atendimento Completo");
        service.setDurationMinutes(60);
        service.setActive(true);
        return service;
    }

    private static Professional professional(Establishment establishment, ServiceItem service) {
        Professional professional = new Professional();
        professional.setId(3L);
        professional.setEstablishment(establishment);
        professional.setName("Profissional 1");
        professional.setActive(true);
        professional.getServices().add(service);
        return professional;
    }

    private static class FakeCatalogService extends CatalogService {
        private final Establishment establishment;
        private final ServiceItem service;
        private final Professional professional;
        private List<Professional> eligible;

        FakeCatalogService(Establishment establishment, ServiceItem service, Professional professional) {
            super(null, null, null);
            this.establishment = establishment;
            this.service = service;
            this.professional = professional;
            this.eligible = List.of(professional);
        }

        @Override
        public Establishment establishment(String slug) {
            return establishment;
        }

        @Override
        public ServiceItem service(Long id, Long est) {
            return service;
        }

        @Override
        public Professional professionalForService(Long id, Long serviceId, Long est) {
            return professional;
        }

        @Override
        public List<Professional> professionalsForService(Long est, Long serviceId) {
            assertThat(est).isEqualTo(establishment.getId());
            assertThat(serviceId).isEqualTo(service.getId());
            return eligible;
        }
    }

    private static class FakeAppointmentService extends AppointmentService {
        private int validated;
        private int created;
        private boolean conflictOnCreate;
        private LocalDate lastSlotsDate;

        FakeAppointmentService() {
            super(null, null, null, null, null, null, null, null, null, null, null, null);
        }

        @Override
        public void validatePublicSlot(Establishment est, Long serviceId, Long professionalId, LocalDate date, LocalTime time) {
            validated++;
        }

        @Override
        public Appointment create(Establishment est, Long serviceId, Long professionalId, LocalDate date, LocalTime time, String name, String phone, String ip, String honeypot, String digest, String browser) {
            if (conflictOnCreate) {
                throw new BookingConflictException(new IllegalStateException("simulated database conflict"));
            }
            created++;
            Appointment appointment = new Appointment();
            appointment.setPublicToken("public-token-123456789012");
            appointment.setStatus(AppointmentStatus.CONFIRMED);
            return appointment;
        }

        @Override
        public List<AppointmentService.Slot> slots(Long est, Long serviceId, Long professionalId, LocalDate date) {
            lastSlotsDate = date;
            return List.of(
                    new AppointmentService.Slot(
                            LocalTime.of(8, 0),
                            LocalTime.of(9, 0),
                            false,
                            AppointmentService.SlotReason.CONFLICT,
                            "Indisponível no momento",
                            "Tente 10:00 com o mesmo profissional."
                    ),
                    new AppointmentService.Slot(
                            LocalTime.of(8, 30),
                            LocalTime.of(9, 30),
                            false,
                            AppointmentService.SlotReason.CONFLICT,
                            "Indisponível no momento",
                            "Tente 10:00 com o mesmo profissional."
                    ),
                    new AppointmentService.Slot(
                            LocalTime.of(9, 0),
                            LocalTime.of(10, 0),
                            false,
                            AppointmentService.SlotReason.DOES_NOT_FIT,
                            "Esse serviço não cabe nesse horário",
                            "Tente 11:00 com o mesmo profissional."
                    ),
                    new AppointmentService.Slot(
                            LocalTime.of(9, 30),
                            LocalTime.of(10, 30),
                            false,
                            AppointmentService.SlotReason.CLOSED,
                            "Fora do horário de atendimento",
                            "Tente outra data."
                    ),
                    new AppointmentService.Slot(
                            LocalTime.of(10, 0),
                            LocalTime.of(11, 0),
                            false,
                            AppointmentService.SlotReason.BLOCKED,
                            "Horário bloqueado",
                            "Fale com o estabelecimento."
                    )
            );
        }
    }

    private static class FakeSettingsService extends EstablishmentSettingsService {
        FakeSettingsService() {
            super(null);
        }

        @Override
        public EstablishmentSettings forEstablishment(Establishment establishment) {
            return EstablishmentSettings.defaultsFor(establishment);
        }
    }
}
