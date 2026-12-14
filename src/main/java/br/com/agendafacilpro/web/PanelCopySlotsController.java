package br.com.agendafacilpro.web;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import br.com.agendafacilpro.domain.Professional;
import br.com.agendafacilpro.domain.ServiceItem;
import br.com.agendafacilpro.service.AppointmentService;
import br.com.agendafacilpro.service.CatalogService;
import br.com.agendafacilpro.service.CurrentUserService;

@Controller
public class PanelCopySlotsController {

    private static final DateTimeFormatter MESSAGE_DATE =
            DateTimeFormatter.ofPattern("EEEE, dd/MM/uuuu", Locale.forLanguageTag("pt-BR"));
    private static final String VIEW = "panel/copy-slots";

    private final CurrentUserService current;
    private final CatalogService catalog;
    private final AppointmentService appointments;
    private final Clock clock;

    public PanelCopySlotsController(CurrentUserService current, CatalogService catalog,
            AppointmentService appointments, Clock clock) {
        this.current = current;
        this.catalog = catalog;
        this.appointments = appointments;
        this.clock = clock;
    }

    @GetMapping("/panel/copy-slots")
    String copySlots(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long serviceId,
            @RequestParam(required = false) Long professionalId,
            Model model) {
        var user = current.user();
        Long establishmentId = user.getEstablishment().getId();
        LocalDate today = LocalDate.now(clock);
        LocalDate selectedDate = date == null ? today : date;
        List<ServiceItem> services = catalog.services(establishmentId);

        model.addAttribute("establishment", user.getEstablishment());
        model.addAttribute("activePage", "agenda");
        model.addAttribute("today", today);
        model.addAttribute("selectedDate", selectedDate);
        model.addAttribute("services", services);
        model.addAttribute("selectedServiceId", serviceId);

        if (selectedDate.isBefore(today) || selectedDate.getYear() > 9999) {
            model.addAttribute("error", "Escolha uma data a partir de hoje.");
            return VIEW;
        }
        if (serviceId == null) {
            return VIEW;
        }

        ServiceItem service = services.stream()
                .filter(item -> Objects.equals(item.getId(), serviceId))
                .findFirst().orElse(null);
        if (service == null) {
            model.addAttribute("error", "Escolha um serviço ativo deste estabelecimento.");
            return VIEW;
        }

        List<Professional> professionals = catalog.professionalsForService(establishmentId, serviceId);
        model.addAttribute("service", service);
        model.addAttribute("professionals", professionals);

        Long selectedProfessionalId = professionalId;
        if (selectedProfessionalId == null && professionals.size() == 1) {
            selectedProfessionalId = professionals.get(0).getId();
        }
        if (selectedProfessionalId == null) {
            return VIEW;
        }

        Long qualifiedId = selectedProfessionalId;
        Professional professional = professionals.stream()
                .filter(item -> Objects.equals(item.getId(), qualifiedId))
                .findFirst().orElse(null);
        if (professional == null) {
            model.addAttribute("error", "Escolha um profissional ativo que realize esse serviço.");
            return VIEW;
        }

        List<SlotOption> options = appointments.slots(establishmentId, serviceId, qualifiedId, selectedDate)
                .stream()
                .filter(AppointmentService.Slot::available)
                .map(slot -> new SlotOption(slot.start(), messageTime(slot.start())))
                .distinct().toList();
        model.addAttribute("professional", professional);
        model.addAttribute("slots", options);
        model.addAttribute("messageDate", MESSAGE_DATE.format(selectedDate));
        return VIEW;
    }

    private static String messageTime(LocalTime time) {
        return time.getHour() + "h" + (time.getMinute() == 0 ? "" : "%02d".formatted(time.getMinute()));
    }

    public record SlotOption(LocalTime start, String messageTime) {
    }
}
