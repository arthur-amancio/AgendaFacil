package br.com.agendafacilpro.web;

import br.com.agendafacilpro.domain.*;
import br.com.agendafacilpro.service.*;
import br.com.agendafacilpro.web.form.PublicBookingForm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;

@Controller
public class PublicBookingController {

    private final CatalogService catalog;
    private final AppointmentService appointments;
    private final EstablishmentSettingsService settings;
    private final Clock clock;

    private static final List<FlowStep> FLOW_STEPS = List.of(
            new FlowStep(1, "Serviço"),
            new FlowStep(2, "Profissional"),
            new FlowStep(3, "Data"),
            new FlowStep(4, "Horário"),
            new FlowStep(5, "Dados"),
            new FlowStep(6, "Confirmação")
    );

    public record FlowStep(int number, String label) {
    }

    public PublicBookingController(CatalogService c, AppointmentService a, EstablishmentSettingsService settings, Clock clock) {
        catalog = c;
        appointments = a;
        this.settings = settings;
        this.clock = clock;
    }

    @GetMapping("/agenda/{slug}")
    String establishment(@PathVariable String slug, Model model) {
        Establishment e = catalog.establishment(slug);
        model.addAttribute("establishment", e);
        model.addAttribute("services", catalog.services(e.getId()));
        model.addAttribute("settings", settings.forEstablishment(e));
        addFlow(model, 1);
        return "public/establishment";
    }

    @GetMapping("/agenda/{slug}/servicos/{serviceId}/profissionais")
    String professionals(@PathVariable String slug, @PathVariable Long serviceId, Model model) {
        Establishment e = catalog.establishment(slug);
        List<Professional> eligible = catalog.professionalsForService(e.getId(), serviceId);
        if (eligible.size() == 1) {
            String slotsPath = UriComponentsBuilder
                    .fromPath("/agenda/{slug}/servicos/{serviceId}/profissionais/{professionalId}/horarios")
                    .encode()
                    .buildAndExpand(e.getSlug(), serviceId, eligible.get(0).getId())
                    .toUriString();
            return "redirect:" + slotsPath;
        }
        model.addAttribute("establishment", e);
        model.addAttribute("service", catalog.service(serviceId, e.getId()));
        model.addAttribute("professionals", eligible);
        model.addAttribute("settings", settings.forEstablishment(e));
        addFlow(model, 2);
        return "public/professionals";
    }

    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    @GetMapping(value = "/agenda/{slug}/servicos/{serviceId}/profissionais/{professionalId}/horarios", params = "!dateBr")
    String slots(@PathVariable String slug, @PathVariable Long serviceId, @PathVariable Long professionalId, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Model model) {
        return slotsModel(slug, serviceId, professionalId, date, false, null, model);
    }

    @GetMapping(value = "/agenda/{slug}/servicos/{serviceId}/profissionais/{professionalId}/horarios", params = "dateBr")
    String slotsBrazilian(@PathVariable String slug, @PathVariable Long serviceId, @PathVariable Long professionalId,
                          @RequestParam String dateBr, @RequestParam(required = false) String date,
                          Model model, HttpServletResponse response) {
        LocalDate parsed = null;
        if (date == null && dateBr.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}")) {
            try {
                parsed = LocalDate.parse(dateBr, BR_DATE);
                if (parsed.getYear() == 0) parsed = null;
            } catch (DateTimeException ignored) {
                // Invalid civil date; never show appointments for the wrong day.
            }
        }
        if (parsed != null) return slotsModel(slug, serviceId, professionalId, parsed, false, null, model);
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        String input = dateBr.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}") ? dateBr : "";
        return slotsModel(slug, serviceId, professionalId, null, true, input, model);
    }

    private String slotsModel(String slug, Long serviceId, Long professionalId, LocalDate date,
                              boolean dateError, String input, Model model) {
        Establishment e = catalog.establishment(slug);
        LocalDate today = LocalDate.now(clock);
        LocalDate selected = date == null ? today : date;
        List<AppointmentService.Slot> slots = dateError ? List.of() : appointments.slots(e.getId(), serviceId, professionalId, selected);
        model.addAttribute("establishment", e);
        model.addAttribute("service", catalog.service(serviceId, e.getId()));
        model.addAttribute("professional", catalog.professionalForService(professionalId, serviceId, e.getId()));
        model.addAttribute("canChooseDifferentProfessional", catalog.professionalsForService(e.getId(), serviceId).size() > 1);
        model.addAttribute("todayDate", today);
        model.addAttribute("selectedDate", selected);
        model.addAttribute("dateError", dateError);
        model.addAttribute("dateInput", dateError ? input : BR_DATE.format(selected));
        model.addAttribute("slots", slots);
        model.addAttribute("closedDay", !dateError && slots.isEmpty());
        model.addAttribute("slotSuggestions", slotSuggestions(slots));
        model.addAttribute("settings", settings.forEstablishment(e));
        addFlow(model, 4);
        return "public/slots";
    }

    @GetMapping("/agenda/{slug}/servicos/{serviceId}/profissionais/{professionalId}/dados")
    String data(@PathVariable String slug, @PathVariable Long serviceId, @PathVariable Long professionalId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime time, Model model) {
        Establishment e = catalog.establishment(slug);
        dataModel(model, e, serviceId, professionalId, date, time, null, null);
        return "public/data";
    }

    @PostMapping("/agenda/{slug}/revisar")
    String review(@PathVariable String slug, @Valid @ModelAttribute PublicBookingForm form, BindingResult binding,
                  HttpServletRequest request, Model model, HttpServletResponse response) {
        Establishment e = catalog.establishment(slug);
        if (binding.hasErrors()) {
            return publicFormError(model, e, form, bindingMessage(binding), response);
        }
        try {
            appointments.validatePublicSlot(e, form.serviceId(), form.professionalId(), form.date(), form.time());
        } catch (BusinessException exception) {
            return publicBusinessError(model, e, form, exception, response);
        }
        dataModel(model, e, form.serviceId(), form.professionalId(), form.date(), form.time(), form.customerName(), form.customerPhone());
        model.addAttribute("website", form.website());
        model.addAttribute("reviewNonce", BookingReviews.issue(request.getSession(), e.getId(), form, clock.instant()));
        addFlow(model, 6);
        return "public/confirm";
    }

    @PostMapping("/agenda/{slug}/editar")
    String edit(@PathVariable String slug, @Valid @ModelAttribute PublicBookingForm form, BindingResult binding,
                Model model, HttpServletResponse response) {
        Establishment e = catalog.establishment(slug);
        if (binding.hasErrors()) {
            return publicFormError(model, e, form, bindingMessage(binding), response);
        }
        dataModel(model, e, form.serviceId(), form.professionalId(), form.date(), form.time(),
                form.customerName(), form.customerPhone());
        model.addAttribute("website", form.website());
        return "public/data";
    }

    @PostMapping("/agenda/{slug}/confirmar")
    String confirm(@PathVariable String slug, @Valid @ModelAttribute PublicBookingForm form, BindingResult binding,
                   HttpServletRequest request, Model model, HttpServletResponse response) {
        Establishment e = catalog.establishment(slug);
        if (binding.hasErrors()) {
            return publicFormError(model, e, form, bindingMessage(binding), response);
        }
        try {
            var review = BookingReviews.verify(request.getSession(false), request.getParameter("reviewNonce"),
                    e.getId(), form, clock.instant());
            Appointment a = appointments.create(e, form.serviceId(), form.professionalId(), form.date(), form.time(), form.customerName(), form.customerPhone(), request.getRemoteAddr(), form.website(), review.digest(), review.browser());
            return "redirect:/agenda/" + slug + "/sucesso/" + a.getPublicToken();
        } catch (BusinessException exception) {
            return publicBusinessError(model, e, form, exception, response);
        }
    }

    @GetMapping("/agenda/{slug}/sucesso/{publicToken:[A-Za-z0-9_-]{24,64}}")
    String success(@PathVariable String slug, @PathVariable String publicToken, Model model) {
        Establishment e = catalog.establishment(slug);
        model.addAttribute("summary", appointments.summary(e, publicToken));
        addFlow(model, 6);
        return "public/success";
    }

    private void dataModel(Model model, Establishment establishment, Long serviceId, Long professionalId, LocalDate date, LocalTime time, String customerName, String customerPhone) {
        model.addAttribute("establishment", establishment);
        model.addAttribute("service", catalog.service(serviceId, establishment.getId()));
        model.addAttribute("professional", catalog.professionalForService(professionalId, serviceId, establishment.getId()));
        model.addAttribute("settings", settings.forEstablishment(establishment));
        model.addAttribute("selectedDate", date);
        model.addAttribute("selectedTime", time);
        model.addAttribute("customerName", customerName);
        model.addAttribute("customerPhone", customerPhone);
        model.addAttribute("customerPhoneDisplay", formatPhoneDisplay(customerPhone));
        addFlow(model, 5);
    }

    // Presentation only: never change the posted value or broaden domain validation.
    static String formatPhoneDisplay(String phone) {
        if (phone == null || !phone.matches("[0-9]{10,11}|55[0-9]{11}")) return phone;
        boolean countryCode = phone.length() == 13;
        String national = countryCode ? phone.substring(2) : phone;
        return (countryCode ? "+55 " : "") + "(" + national.substring(0, 2) + ") "
                + national.substring(2, national.length() - 4) + "-" + national.substring(national.length() - 4);
    }

    private void addFlow(Model model, int currentStep) {
        model.addAttribute("flowSteps", FLOW_STEPS);
        model.addAttribute("currentStep", currentStep);
        model.addAttribute("currentStepLabel", FLOW_STEPS.stream()
                .filter(step -> step.number() == currentStep)
                .map(FlowStep::label)
                .findFirst()
                .orElse(""));
        model.addAttribute("flowProgress", currentStep * 100 / FLOW_STEPS.size());
    }

    private List<String> slotSuggestions(List<AppointmentService.Slot> slots) {
        return slots.stream()
                .map(AppointmentService.Slot::suggestionText)
                .filter(text -> text != null && !text.isBlank())
                .distinct()
                .limit(3)
                .toList();
    }

    private String publicFormError(Model model, Establishment establishment, PublicBookingForm form, String message,
                                   HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        if (form != null && form.hasTarget()) {
            dataModel(model, establishment, form.serviceId(), form.professionalId(), form.date(), form.time(), form.customerName(), form.customerPhone());
            model.addAttribute("error", message);
            return "public/data";
        }
        model.addAttribute("title", "Verifique os dados");
        model.addAttribute("message", "Verifique os dados e tente novamente.");
        return "error";
    }

    private String publicBusinessError(Model model, Establishment establishment, PublicBookingForm form,
                                       BusinessException exception, HttpServletResponse response) {
        dataModel(model, establishment, form.serviceId(), form.professionalId(), form.date(), form.time(),
                form.customerName(), form.customerPhone());
        response.setStatus(statusFor(exception).value());
        model.addAttribute("error", exception.publicMessage());
        return "public/data";
    }

    private HttpStatus statusFor(BusinessException exception) {
        if (exception instanceof ResourceNotFoundException) {
            return HttpStatus.NOT_FOUND;
        }
        if (exception instanceof StateConflictException) {
            return HttpStatus.CONFLICT;
        }
        return HttpStatus.BAD_REQUEST;
    }

    private String bindingMessage(BindingResult binding) {
        return PublicValidationMessages.from(binding);
    }
}
