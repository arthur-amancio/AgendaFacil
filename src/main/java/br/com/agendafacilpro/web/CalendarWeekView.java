package br.com.agendafacilpro.web;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.service.DashboardService.Day;

/**
 * Presentation-only rows for the panel's weekly calendar. Rows represent
 * distinct appointment start times, not available slots or duration blocks.
 */
public record CalendarWeekView(List<Day> days, List<Row> rows) {

    public record Cell(List<Appointment> appointments) {
    }

    public record Row(LocalTime time, List<Cell> cells) {
    }

    public static CalendarWeekView from(List<Day> days) {
        TreeSet<LocalTime> times = new TreeSet<>();
        for (Day day : days) {
            day.appointments().stream()
                    .map(appointment -> appointment.getStartAt().toLocalTime())
                    .forEach(times::add);
        }

        List<Row> rows = new ArrayList<>();
        for (LocalTime time : times) {
            List<Cell> cells = days.stream()
                    .map(day -> new Cell(day.appointments().stream()
                            .filter(appointment -> appointment.getStartAt().toLocalTime().equals(time))
                            .sorted(Comparator.comparing(Appointment::getStartAt))
                            .toList()))
                    .toList();
            rows.add(new Row(time, cells));
        }
        return new CalendarWeekView(List.copyOf(days), List.copyOf(rows));
    }
}
