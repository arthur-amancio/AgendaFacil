package br.com.agendafacilpro.web;

import java.time.Clock;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import br.com.agendafacilpro.domain.AppUser;
import br.com.agendafacilpro.service.CurrentUserService;
import br.com.agendafacilpro.service.DailyAgendaService;

@Controller
public class DailyAgendaController {
    private final CurrentUserService current;
    private final DailyAgendaService agenda;
    private final Clock clock;

    public DailyAgendaController(CurrentUserService current, DailyAgendaService agenda, Clock clock) {
        this.current = current;
        this.agenda = agenda;
        this.clock = clock;
    }

    @GetMapping("/panel")
    String day(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
               Model model) {
        AppUser user = shell(model);
        LocalDate today = LocalDate.now(clock);
        LocalDate selected = date == null ? today : date;
        model.addAttribute("selectedDate", selected);
        model.addAttribute("todayDate", today);
        model.addAttribute("previousDate", selected.minusDays(1));
        model.addAttribute("nextDate", selected.plusDays(1));
        model.addAttribute("dayRows", agenda.day(user.getEstablishment().getId(), selected));
        return "panel/daily-agenda";
    }

    @GetMapping("/panel/appointments/{id}")
    String detail(@PathVariable Long id,
                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                  Model model) {
        AppUser user = shell(model);
        DailyAgendaService.Detail detail = agenda.detail(user.getEstablishment().getId(), id);
        model.addAttribute("detail", detail);
        model.addAttribute("backDate", date == null ? detail.row().startAt().toLocalDate() : date);
        return "panel/appointment-detail";
    }

    private AppUser shell(Model model) {
        AppUser user = current.user();
        model.addAttribute("user", user);
        model.addAttribute("establishment", user.getEstablishment());
        model.addAttribute("activePage", "dashboard");
        return user;
    }
}
