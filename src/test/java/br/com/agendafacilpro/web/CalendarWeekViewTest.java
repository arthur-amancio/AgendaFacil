package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.agendafacilpro.domain.Appointment;
import br.com.agendafacilpro.service.DashboardService.Day;

class CalendarWeekViewTest {

    @Test
    void alignsStartTimesAcrossWeekAndKeepsAllBusyAppointmentsInSameCell() {
        LocalDate monday = LocalDate.of(2030, 1, 7);
        List<Day> days = new ArrayList<>();
        List<Appointment> created = new ArrayList<>();
        for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
            List<Appointment> appointments = new ArrayList<>();
            if (dayIndex == 0) {
                appointments.add(appointment(monday, LocalTime.of(9, 0)));
                appointments.add(appointment(monday, LocalTime.of(9, 0)));
                for (int index = 1; index < 13; index++) {
                    appointments.add(appointment(monday, LocalTime.of(9, 0).plusMinutes(index * 30L)));
                }
            } else if (dayIndex <= 6) {
                appointments.add(appointment(monday.plusDays(dayIndex), LocalTime.of(10, 0)));
                if (dayIndex <= 5) {
                    appointments.add(appointment(monday.plusDays(dayIndex), LocalTime.of(11, 0)));
                }
            }
            created.addAll(appointments);
            days.add(new Day(monday.plusDays(dayIndex), "Dia " + dayIndex, appointments));
        }

        CalendarWeekView view = CalendarWeekView.from(days);

        assertThat(view.days()).hasSize(7);
        assertThat(view.rows()).extracting(CalendarWeekView.Row::time)
                .containsExactly(
                        LocalTime.of(9, 0), LocalTime.of(9, 30), LocalTime.of(10, 0),
                        LocalTime.of(10, 30), LocalTime.of(11, 0), LocalTime.of(11, 30),
                        LocalTime.of(12, 0), LocalTime.of(12, 30), LocalTime.of(13, 0),
                        LocalTime.of(13, 30), LocalTime.of(14, 0), LocalTime.of(14, 30),
                        LocalTime.of(15, 0));
        assertThat(view.rows().stream().flatMap(row -> row.cells().stream())
                .flatMap(cell -> cell.appointments().stream()).count()).isEqualTo(26);
        assertThat(view.rows().get(0).cells().get(0).appointments()).hasSize(2);
        assertThat(view.rows().stream().filter(row -> row.time().equals(LocalTime.of(10, 0)))
                .findFirst().orElseThrow().cells()).allSatisfy(cell -> {
                    if (cell.appointments().isEmpty()) {
                        assertThat(cell.appointments()).isEmpty();
                    } else {
                        assertThat(cell.appointments()).hasSize(1);
                    }
                });
    }

    private Appointment appointment(LocalDate date, LocalTime time) {
        Appointment appointment = new Appointment();
        appointment.setStartAt(LocalDateTime.of(date, time));
        appointment.setEndAt(LocalDateTime.of(date, time.plusMinutes(30)));
        return appointment;
    }
}
