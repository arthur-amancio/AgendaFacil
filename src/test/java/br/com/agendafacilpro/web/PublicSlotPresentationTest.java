package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.context.WebApplicationContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.EstablishmentSettings;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.CatalogService;
import br.com.agendafacilpro.service.EstablishmentSettingsService;
import br.com.agendafacilpro.ui.AppointmentViewUtil;

class PublicSlotPresentationTest {
    private static final LocalDate DATE = LocalDate.of(2030, 1, 7);
    private final ExtendedModelMap model = new ExtendedModelMap();
    private final MockServletContext servletContext = new MockServletContext();
    private StaticWebApplicationContext context;
    private ThymeleafViewResolver views;
    private PublicBookingController controller;
    private AppointmentService appointments;

    @BeforeEach
    void setUp() {
        context = new StaticWebApplicationContext();
        context.setServletContext(servletContext);
        context.getBeanFactory().registerSingleton("view", new AppointmentViewUtil());
        context.refresh();
        servletContext.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, context);
        var templates = new ClassLoaderTemplateResolver();
        templates.setPrefix("templates/");
        templates.setSuffix(".html");
        templates.setTemplateMode("HTML");
        templates.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(templates);
        views = new ThymeleafViewResolver();
        views.setTemplateEngine(engine);
        views.setCharacterEncoding("UTF-8");
        views.setApplicationContext(context);

        var establishment = new Establishment();
        establishment.setId(1L);
        establishment.setName("Estúdio Horizonte");
        establishment.setSlug("agenda-demo");
        establishment.setDescription("Atendimento com horário marcado para cuidar do seu dia.");
        establishment.setCity("São Paulo");
        var service = new ServiceItem();
        service.setId(2L);
        service.setName("Atendimento completo");
        service.setDescription("Cuidado completo com atendimento personalizado.");
        service.setDurationMinutes(60);
        service.setPrice(new java.math.BigDecimal("120.00"));
        service.setActive(true);
        var professional = new Professional();
        professional.setId(3L);
        professional.setName("Profissional de demonstração");
        professional.setBio("Especialista em atendimento personalizado.");
        professional.setActive(true);
        professional.getServices().add(service);
        var settings = EstablishmentSettings.defaultsFor(establishment);
        var catalog = mock(CatalogService.class);
        var settingsService = mock(EstablishmentSettingsService.class);
        when(catalog.establishment("agenda-demo")).thenReturn(establishment);
        when(catalog.services(1L)).thenReturn(List.of(service));
        when(settingsService.forEstablishment(establishment)).thenReturn(settings);
        appointments = mock(AppointmentService.class);
        when(catalog.service(2L, 1L)).thenReturn(service);
        when(catalog.professionalForService(3L, 2L, 1L)).thenReturn(professional);
        when(catalog.professionalsForService(1L, 2L)).thenReturn(List.of(professional));
        controller = new PublicBookingController(catalog, appointments, settingsService,
                Clock.fixed(Instant.parse("2030-01-08T02:59:00Z"), ZoneId.of("America/Sao_Paulo")));
        controller.establishment("agenda-demo", model);

        model.addAttribute("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "presentation-test-token"));
        model.addAttribute("service", service);
        model.addAttribute("professional", professional);
        model.addAttribute("professionals", List.of(professional));
        model.addAttribute("activeProfessionals", List.of(professional));
        model.addAttribute("activeServices", List.of(service));
        model.addAttribute("selectedDate", DATE);
        model.addAttribute("dateError", false);
        model.addAttribute("dateInput", "07/01/2030");
        model.addAttribute("selectedTime", LocalTime.of(9, 0));
        model.addAttribute("todayDate", DATE);
        model.addAttribute("next7Date", DATE.plusDays(6));
        model.addAttribute("previousDate", DATE.minusDays(1));
        model.addAttribute("nextDate", DATE.plusDays(1));
        model.addAttribute("backDate", DATE);
        model.addAttribute("currentStep", 4);
        model.addAttribute("flowProgress", 67);
        model.addAttribute("closedDay", false);
        model.addAttribute("slotSuggestions", List.of());
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    void availableSlotsComeFirstAndUnavailableIntervalsHaveNoBookingLinks() throws Exception {
        model.addAttribute("slots", List.of(
                slot(11, 30, true), slot(12, 0, true), slot(17, 30, false), slot(18, 0, true)));
        String html = render("public/slots");
        assertThat(html)
                .contains("Horários: Manhã", "Horários: Tarde", "Horários: Noite",
                        "Escolher horário 11:30 até 12:00", "Escolher horário 12:00 até 12:30",
                        "Horário 17:30 até 18:00: Indisponível no momento", "Escolher horário 18:00 até 18:30",
                        "3 horários disponíveis", "1 horário indisponível", "/js/public-slots-navigation.js",
                        "Atendimento completo", "Profissional de demonstração", "/css/public-slots.css",
                        "aria-disabled=\"true\"")
                .doesNotContain("Escolher horário 17:30");
        assertThat(html.indexOf("Horários: Manhã")).isLessThan(html.indexOf("Horários: Tarde"));
        assertThat(html.indexOf("Horários: Tarde")).isLessThan(html.indexOf("Horários: Noite"));
        int disclosure = html.indexOf("<details class=\"unavailable-slots\"");
        assertThat(disclosure).isGreaterThan(html.indexOf("Escolher horário 18:00 até 18:30"));
        assertThat(html.substring(disclosure, html.indexOf("</details>", disclosure)))
                .doesNotContain("/dados?", " open=").contains("17:30 até 18:00", "Indisponível no momento");
        assertThat(html.split("/dados\\?", -1)).hasSize(4);
    }

    @Test
    void unavailableAndClosedDaysHaveDistinctMessages() throws Exception {
        model.addAttribute("slots", List.of(slot(10, 0, false)));
        assertThat(render("public/slots")).contains("Nenhum horário livre nesta data", "1 horário indisponível", "Horário 10:00 até 10:30")
                .doesNotContain("Horários: Manhã", "Horários: Tarde", "Horários: Noite", "class=\"slot available\"");
        model.addAttribute("slots", List.of());
        model.addAttribute("closedDay", true);
        assertThat(render("public/slots")).contains("Sem atendimento nesta data")
                .doesNotContain("Nenhum horário livre nesta data", "Horários: Manhã", "Horários: Tarde", "Horários: Noite", "class=\"unavailable-slots\"");
    }

    @Test
    void serverTodayUsesBookingClockAcrossUtcMidnightAndSelectionIsIndependent() {
        when(appointments.slots(1L, 2L, 3L, DATE)).thenReturn(List.of());
        when(appointments.slots(1L, 2L, 3L, DATE.plusDays(10))).thenReturn(List.of());
        assertThat(controller.slots("agenda-demo", 2L, 3L, null, model)).isEqualTo("public/slots");
        assertThat(model.get("todayDate")).isEqualTo(DATE);
        assertThat(model.get("selectedDate")).isEqualTo(DATE);
        controller.slots("agenda-demo", 2L, 3L, DATE.plusDays(10), model);
        assertThat(model.get("todayDate")).isEqualTo(DATE);
        assertThat(model.get("selectedDate")).isEqualTo(DATE.plusDays(10));
    }

    @Test
    void quickDatesUsePortugueseLabelsAndRealGetLinksWithSeparateTodayAndSelectedStates() throws Exception {
        model.addAttribute("slots", List.of(slot(10, 0, true)));
        model.addAttribute("selectedDate", DATE.plusDays(1));
        model.addAttribute("dateInput", "08/01/2030");
        model.addAttribute("slotSuggestions", List.of("Consulte outro horário"));
        String html = render("public/slots");
        assertThat(html).contains("segunda-feira, 07/01/2030, hoje", "terça-feira, 08/01/2030, selecionada",
                "href=\"/agenda/agenda-demo/servicos/2/profissionais/3/horarios?date=2030-01-08#horarios-disponiveis\"",
                "aria-current=\"date\"", "data-quick-date=\"2030-01-13\"",
                "type=\"text\"", "name=\"dateBr\"", "value=\"08/01/2030\"", "id=\"booking-date-format\"",
                "id=\"horarios-disponiveis\" tabindex=\"-1\"");
        assertThat(html.split("data-quick-date=", -1)).hasSize(8);
        assertThat(html.indexOf("id=\"horarios-disponiveis\"")).isLessThan(html.indexOf("Consulte outro horário"));
        model.addAttribute("selectedDate", DATE.plusDays(11));
        model.addAttribute("dateInput", "18/01/2030");
        assertThat(render("public/slots")).contains("18/01/2030", "value=\"18/01/2030\"")
                .doesNotContain("aria-current=\"date\"");
    }

    @Test
    void legacyModelsWithoutDateErrorOrDateInputStillRenderCalendar() throws Exception {
        model.remove("dateError");
        model.remove("dateInput");
        model.addAttribute("slots", List.of(slot(10, 0, true)));
        assertThat(render("public/slots")).contains("value=\"07/01/2030\"", "aria-current=\"date\"", "Escolher horário 10:00")
                .doesNotContain("Data inválida");
    }

    @Test
    void invalidBrazilianDateRendersCorrectionWithoutMisleadingSelectedDateOrBookingLinks() throws Exception {
        var response = new MockHttpServletResponse();
        assertThat(controller.slotsBrazilian("agenda-demo", 2L, 3L, "31/02/2030", null, model, response))
                .isEqualTo("public/slots");
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(render("public/slots")).contains("Data inválida", "value=\"31/02/2030\"", "aria-invalid=\"true\"")
                .doesNotContain("aria-current=\"date\"", "Disponibilidade para", "Nenhum horário livre", "Sem atendimento nesta data", "/dados?");
    }

    private AppointmentService.Slot slot(int hour, int minute, boolean available) {
        var time = LocalTime.of(hour, minute);
        return new AppointmentService.Slot(time, time.plusMinutes(30), available,
                available ? AppointmentService.SlotReason.AVAILABLE : AppointmentService.SlotReason.CONFLICT,
                available ? "Disponível" : "Indisponível no momento", null);
    }

    private String render(String template) throws Exception {
        var request = new MockHttpServletRequest(servletContext);
        var response = new MockHttpServletResponse();
        request.setAttribute("_csrf", model.get("_csrf"));
        var view = views.resolveViewName(template, Locale.forLanguageTag("pt-BR"));
        assertThat(view).isNotNull();
        view.render(model, request, response);
        return response.getContentAsString();
    }
}
