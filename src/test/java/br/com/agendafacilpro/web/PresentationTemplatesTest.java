package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import br.com.agendafacilpro.domain.AppointmentStatus;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.domain.EstablishmentSettings;
import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.CatalogService;
import br.com.agendafacilpro.service.DailyAgendaService;
import br.com.agendafacilpro.service.DashboardService;
import br.com.agendafacilpro.service.EstablishmentSettingsService;
import br.com.agendafacilpro.service.ManualAppointmentRequest;
import br.com.agendafacilpro.ui.AppointmentViewUtil;

class PresentationTemplatesTest {
    private static final LocalDate DATE = LocalDate.of(2030, 1, 7);
    private static final Pattern POST_FORM = Pattern.compile("<form\\b[^>]*method=\"post\"[^>]*>(.*?)</form>", Pattern.DOTALL);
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
        model.addAttribute("dateInput", "07/01/2030");
        model.addAttribute("dateError", false);
        model.addAttribute("selectedTime", LocalTime.of(9, 0));
        model.addAttribute("todayDate", DATE);
        model.addAttribute("next7Date", DATE.plusDays(6));
        model.addAttribute("previousDate", DATE.minusDays(1));
        model.addAttribute("nextDate", DATE.plusDays(1));
        model.addAttribute("backDate", DATE);
        var dailyRow = new DailyAgendaService.Row(8L, "Oitavo cliente", "Corte", "Profissional",
                DATE.atTime(9, 0), DATE.atTime(9, 30), AppointmentStatus.CONFIRMED);
        model.addAttribute("dayRows", List.of(dailyRow));
        model.addAttribute("detail", new DailyAgendaService.Detail(dailyRow, "11912345678",
                "https://wa.me/5511912345678", null));

        model.addAttribute("customerName", "Cliente de demonstração");
        model.addAttribute("customerPhone", "11999999999");
        model.addAttribute("reviewNonce", "a".repeat(64));
        model.addAttribute("slots", List.of(
                new AppointmentService.Slot(LocalTime.of(9, 0), LocalTime.of(10, 0),
                        true, AppointmentService.SlotReason.AVAILABLE, "Disponível", null),
                new AppointmentService.Slot(LocalTime.of(10, 0), LocalTime.of(11, 0),
                        false, AppointmentService.SlotReason.CONFLICT, "Indisponível no momento", null)));
        model.addAttribute("closedDay", false);
        model.addAttribute("slotSuggestions", List.of());
        model.addAttribute("summary", new AppointmentService.Summary("Cliente", establishment.getName(),
                "agenda-demo", service.getName(), professional.getName(), DATE.atTime(9, 0), DATE.atTime(10, 0),
                "Confirmado", "Seu agendamento está confirmado", "Esperamos você no horário marcado.", null, true));
        model.addAttribute("activePage", "dashboard");
        model.addAttribute("pageTitle", "Painel");
        model.addAttribute("pageSubtitle", "Acompanhe seus atendimentos.");
        model.addAttribute("dashboard", new DashboardService.Data(
                List.of(new DashboardService.Metric("Agendamentos hoje", 0, "Atendimentos do dia")),
                List.of(), List.of(), List.of(), List.of(), List.of()));
        var gridAppointment = new br.com.agendafacilpro.domain.Appointment();
        gridAppointment.setId(88L);
        gridAppointment.setAttendeeName("Cliente da grade");
        gridAppointment.setServiceItem(service);
        gridAppointment.setProfessional(professional);
        gridAppointment.setStartAt(DATE.atTime(9, 0));
        gridAppointment.setEndAt(DATE.atTime(9, 30));
        gridAppointment.setStatus(AppointmentStatus.CONFIRMED);
        model.addAttribute("calendarWeek", CalendarWeekView.from(List.of(
                new DashboardService.Day(DATE, "Seg", List.of(gridAppointment)))));
        model.addAttribute("reports", new DashboardService.Reports(List.of(), List.of()));
        model.addAttribute("filter", new DashboardService.Filter(DATE, DATE.plusDays(6), null, null));
        model.addAttribute("statuses", br.com.agendafacilpro.domain.AppointmentStatus.values());
        model.addAttribute("customers", List.of());
        model.addAttribute("timeBlocks", List.of());
        model.addAttribute("businessHours", List.of());
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "public/establishment", "public/professionals", "public/slots",
            "public/data", "public/confirm", "public/success", "panel/dashboard", "panel/agenda",
            "panel/appointments", "panel/daily-agenda", "panel/appointment-detail", "panel/manual-appointment", "panel/customers", "panel/services", "panel/professionals",
            "panel/time-blocks", "panel/settings", "panel/reports", "error", "error/403", "error/404", "error/500"})
    void templatesRenderAndPreservePostCsrf(String template) throws Exception {
        int step = switch (template) {
            case "public/professionals" -> 2;
            case "public/slots" -> 4;
            case "public/data" -> 5;
            case "public/confirm", "public/success" -> 6;
            default -> 1;
        };
        model.addAttribute("currentStep", step);
        model.addAttribute("flowProgress", step * 100 / 6);
        String html = render(template);
        assertThat(html).contains("/css/app.css").doesNotContainPattern("\\sth:[\\w-]+=\"");
        var forms = POST_FORM.matcher(html);
        while (forms.find()) {
            assertThat(forms.group(1)).as("CSRF em %s", template)
                    .contains("name=\"_csrf\"", "value=\"presentation-test-token\"");
        }
        if (template.startsWith("public/")) {
            String stepper = html.substring(html.indexOf("<ol>"), html.indexOf("</ol>"));
            assertThat(Pattern.compile("<li\\b").matcher(stepper).results().count()).isEqualTo(6);
            assertThat(stepper).contains("aria-current=\"step\"");
            assertThat(html).contains("Seu agendamento").doesNotContainPattern("Etapas? [0-9]");
            if (template.equals("public/slots")) {
                assertThat(html).contains("Data e horário");
            }
            if (template.equals("public/success")) {
                assertThat(html).contains("Pedido enviado");
            }
            assertThat(Pattern.compile("class=\"\\s*done\\s*\"").matcher(stepper).results().count()).isEqualTo(step - 1);
        }
        if (template.startsWith("panel/")) {
            for (String route : List.of("/panel", "/panel/agenda", "/panel/appointments", "/panel/customers",
                    "/panel/services", "/panel/professionals", "/panel/time-blocks", "/panel/settings", "/panel/reports")) {
                assertThat(html).contains("href=\"" + route + "\"");
            }
            assertThat(html).contains("aria-current=\"page\"");
        }
    }

    @Test
    void copySlotsRendersShareableChoicesAndNeverExposesCustomerContact() throws Exception {
        model.addAttribute("activePage", "agenda");
        model.addAttribute("today", DATE);
        model.addAttribute("selectedServiceId", 2L);
        model.addAttribute("messageDate", "segunda-feira, 07/01/2030");
        model.addAttribute("slots", List.of(new PanelCopySlotsController.SlotOption(LocalTime.of(9, 30), "9h30")));
        String html = render("panel/copy-slots");
        assertThat(html).contains("Copiar horários", "data-slot-choice", "value=\"9h30\"",
                        "segunda-feira, 07/01/2030", "/js/copy-slots.js", "/panel?date=2030-01-07")
                .doesNotContain("11999999999", "Cliente de demonstração");
    }

    @Test
    void copySlotsRendersEmptyStateWithoutCopyButton() throws Exception {
        model.addAttribute("today", DATE);
        model.addAttribute("slots", List.of());
        assertThat(render("panel/copy-slots"))
                .contains("Não há horários disponíveis")
                .doesNotContain("data-copy-button");
    }

    @Test
    void loginKeepsAuthenticationContractAndNeutralPlaceholder() throws Exception {
        assertThat(render("login")).contains("action=\"/login\"", "method=\"post\"", "name=\"email\"",
                "name=\"password\"", "placeholder=\"voce@empresa.com\"").doesNotContain("admin@demo.local");
    }

    @Test
    void messagesRemainEscapedAndTemplatesNeverUseUnescapedHtml() throws Exception {
        model.addAttribute("error", "<script>alert('unsafe')</script>");
        assertThat(render("public/data")).contains("&lt;script&gt;").doesNotContain("<script>alert");
        try (var files = Files.walk(Path.of("src/main/resources/templates"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".html")).toList()) {
                assertThat(Files.readString(file)).as(file.toString()).doesNotContain("th:utext");
            }
        }
    }

    @Test
    void dailyAgendaKeepsContactBehindDetailsAndPreservesDate() throws Exception {
        String day = render("panel/daily-agenda");
        assertThat(day).contains("Oitavo cliente", "/panel/appointments/8?date=" + DATE,
                "/panel/appointments/new?date=" + DATE, "/panel/copy-slots?date=" + DATE,
                "Outra data", "DD/MM/AAAA", "name=\"datePtBr\"", "value=\"07/01/2030\"")
                .doesNotContain("11912345678", "wa.me");
        assertThat(render("panel/appointment-detail")).contains("/panel?date=" + DATE,
                "https://wa.me/5511912345678");
        assertThat(render("panel/manual-appointment")).contains("name=\"returnDate\"", "value=\"" + DATE + "\"");
    }

    @Test
    void selectedDateIsRepeatedInDailyResultsWithMachineReadableDateAndCount() throws Exception {
        model.addAttribute("selectedDate", DATE.plusDays(2));
        String html = render("panel/daily-agenda");
        assertThat(html).contains("aria-describedby=\"daily-agenda-date\"", "id=\"daily-agenda-date\"",
                "datetime=\"2030-01-09\">09/01/2030", "aria-label=\"1 agendamento\"");
        assertThat(html.indexOf("id=\"daily-agenda-date\"")).isLessThan(html.indexOf("class=\"daily-list\""));
        model.addAttribute("dayRows", List.of());
        assertThat(render("panel/daily-agenda")).contains("09/01/2030", "aria-label=\"0 agendamentos\"",
                "Nenhum agendamento para este dia.");
    }

    @Test
    void compactSummaryPreservesBookingDetailsAndPriceVisibility() throws Exception {
        for (String template : List.of("public/data", "public/confirm")) {
            String html = render(template);
            assertThat(html).contains("/css/public-compact-summary.css", "Atendimento completo",
                    "Profissional de demonstração", "60 min", "R$ 120,00", "07/01/2030", "09:00");
        }
        String review = render("public/confirm");
        assertThat(review).contains("Cliente de demonstração", "11999999999",
                "name=\"customerName\" value=\"Cliente de demonstração\"",
                "name=\"customerPhone\" value=\"11999999999\"")
                .doesNotContain("customerName=", "customerPhone=");
        ((EstablishmentSettings) model.get("settings")).setShowPricesOnPublicPage(false);
        assertThat(render("public/data")).doesNotContain("R$ 120,00", "<dt>Valor</dt>");
        assertThat(render("public/confirm")).doesNotContain("R$ 120,00", "<dt>Valor</dt>");
    }

    @Test
    void manualConflictFormKeepsSubmittedDataAndAcceptsMinuteAnchoredTimes() throws Exception {
        model.addAttribute("manualRequest", new ManualAppointmentRequest(
                "Ana Cliente", "17988887777", 2L, 3L, DATE.plusDays(1), LocalTime.of(9, 5), "Uma nota", true));

        assertThat(render("panel/manual-appointment"))
                .contains("name=\"customerName\" value=\"Ana Cliente\"", "name=\"customerPhone\" value=\"17988887777\"",
                        "name=\"date\" type=\"date\" value=\"" + DATE.plusDays(1) + "\"",
                        "name=\"time\" type=\"time\" step=\"60\" value=\"09:05\"", "Uma nota",
                        "value=\"2\" selected=", "value=\"3\" selected=", "checked=");
    }

    @Test
    void publicFlowKeepsRoutesPayloadCsrfAndHoneypotContracts() throws Exception {
        assertThat(render("public/establishment"))
                .contains("/agenda/agenda-demo/servicos/2/profissionais");
        assertThat(render("public/professionals"))
                .contains("/agenda/agenda-demo/servicos/2/profissionais/3/horarios");
        assertThat(render("public/slots"))
                .contains("/agenda/agenda-demo/servicos/2/profissionais/3/dados")
                .contains("name=\"dateBr\"", "DD/MM/AAAA", "date=2030-01-07");

        String data = render("public/data");
        assertThat(data)
                .contains("action=\"/agenda/agenda-demo/revisar\"", "method=\"post\"",
                        "name=\"serviceId\"", "name=\"professionalId\"", "name=\"date\"",
                        "name=\"time\"", "name=\"customerName\"", "name=\"customerPhone\"",
                        "name=\"website\"", "class=\"hp\"", "name=\"_csrf\"")
                .doesNotContain("name=\"reviewNonce\"");

        String confirm = render("public/confirm");
        assertThat(confirm)
                .contains("action=\"/agenda/agenda-demo/confirmar\"", "method=\"post\"",
                        "name=\"customerName\"", "name=\"customerPhone\"", "name=\"website\"",
                        "name=\"_csrf\"", "name=\"reviewNonce\" value=\"" + "a".repeat(64) + "\"",
                        "formaction=\"/agenda/agenda-demo/editar\"", "Voltar e corrigir")
                .doesNotContain("onclick=\"history.back()\"", "customerName=", "customerPhone=");
    }

    @Test
    void slotsBackLinkReturnsToServicesOnlyWhenThereIsNoOtherProfessional() throws Exception {
        model.addAttribute("canChooseDifferentProfessional", false);
        assertThat(render("public/slots"))
                .contains("href=\"/agenda/agenda-demo\">← Voltar para serviços")
                .doesNotContain("← Trocar profissional");

        model.addAttribute("canChooseDifferentProfessional", true);
        assertThat(render("public/slots"))
                .contains("href=\"/agenda/agenda-demo/servicos/2/profissionais\">← Trocar profissional")
                .doesNotContain("← Voltar para serviços");
    }

    @Test
    void slotsKeepCombinedStepsAndExplainUnavailableTimes() throws Exception {
        String html = render("public/slots");

        assertThat(html)
                .contains("Data e horário", "role=\"list\"", "aria-disabled=\"true\"",
                        "Indisponível no momento", "Não disponível", "Escolher horário")
                .contains("aria-current=\"step\"");
    }

    @Test
    void publicEmptyAndSuccessStatesStayHumanAndDoNotExposeInternalIdentifiers() throws Exception {
        model.addAttribute("services", List.of());
        assertThat(render("public/establishment"))
                .contains("role=\"status\"", "Nenhum serviço disponível agora");

        model.addAttribute("professionals", List.of());
        assertThat(render("public/professionals"))
                .contains("role=\"status\"", "Nenhum profissional disponível");

        String success = render("public/success");
        assertThat(success)
                .contains("Seu agendamento está confirmado", "Dados do seu atendimento")
                .doesNotContain("public-token", "publicToken", "appointmentId", "Agendamento #");
    }

    @Test
    void publicReceiptShowsInertPixOnlyForMachineConfirmedState() throws Exception {
        assertThat(render("public/success"))
                .contains("Você pode pagar na barbearia", "Pagar agora com Pix</button>",
                        "disabled", "Nenhuma cobrança foi criada.")
                .doesNotContain("<form");

        var displayed = (AppointmentService.Summary) model.get("summary");
        model.addAttribute("summary", new AppointmentService.Summary(displayed.customer(), displayed.establishment(),
                displayed.establishmentSlug(), displayed.service(), displayed.professional(), displayed.start(),
                displayed.end(), displayed.status(), displayed.statusMessage(), displayed.nextStep(),
                displayed.whatsappUrl(), false));
        assertThat(render("public/success")).doesNotContain("Pagar agora com Pix", "receipt-payment-title");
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
