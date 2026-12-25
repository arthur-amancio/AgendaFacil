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
        var controller = new PublicBookingController(catalog, mock(AppointmentService.class), settingsService,
                Clock.fixed(Instant.parse("2030-01-07T12:00:00Z"), ZoneId.of("America/Sao_Paulo")));
        controller.establishment("agenda-demo", model);

        model.addAttribute("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "presentation-test-token"));
        model.addAttribute("service", service);
        model.addAttribute("professional", professional);
        model.addAttribute("professionals", List.of(professional));
        model.addAttribute("activeProfessionals", List.of(professional));
        model.addAttribute("activeServices", List.of(service));
        model.addAttribute("selectedDate", DATE);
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
    void periodsContainAllSlotsWithBoundaryTimesAndNoDuplicateBookingLinks() throws Exception {
        model.addAttribute("slots", List.of(
                slot(11, 30, true), slot(12, 0, true), slot(17, 30, false), slot(18, 0, true)));
        String html = render("public/slots");
        assertThat(html)
                .contains("Horários: Manhã", "Horários: Tarde", "Horários: Noite",
                        "Escolher horário 11:30 até 12:00", "Escolher horário 12:00 até 12:30",
                        "Horário 17:30: Indisponível no momento", "Escolher horário 18:00 até 18:30",
                        "Atendimento completo", "Profissional de demonstração", "/css/public-slots.css",
                        "aria-disabled=\"true\"")
                .doesNotContain("Escolher horário 17:30");
        assertThat(html.indexOf("Horários: Manhã")).isLessThan(html.indexOf("Horários: Tarde"));
        assertThat(html.indexOf("Horários: Tarde")).isLessThan(html.indexOf("Horários: Noite"));
        assertThat(html.split("/dados\\?", -1)).hasSize(4);
    }

    @Test
    void unavailableAndClosedDaysHaveDistinctMessages() throws Exception {
        model.addAttribute("slots", List.of(slot(10, 0, false)));
        assertThat(render("public/slots")).contains("Nenhum horário livre nesta data", "Horários: Manhã")
                .doesNotContain("Horários: Tarde", "Horários: Noite", "class=\"slot available\"");
        model.addAttribute("slots", List.of());
        model.addAttribute("closedDay", true);
        assertThat(render("public/slots")).contains("Sem atendimento nesta data")
                .doesNotContain("Nenhum horário livre nesta data", "Horários: Manhã", "Horários: Tarde", "Horários: Noite");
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
