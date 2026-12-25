package br.com.agendafacilpro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import br.com.agendafacilpro.domain.AppUser;
import br.com.agendafacilpro.domain.Establishment;
import br.com.agendafacilpro.service.CurrentUserService;
import br.com.agendafacilpro.service.DailyAgendaService;

class DailyAgendaControllerTest {
    private final CurrentUserService current = mock(CurrentUserService.class);
    private final DailyAgendaService agenda = mock(DailyAgendaService.class);
    private DailyAgendaController controller;

    @BeforeEach
    void setUp() {
        var establishment = new Establishment();
        establishment.setId(7L);
        establishment.setName("Barbearia demo");
        establishment.setSlug("demo");
        var user = new AppUser();
        user.setEstablishment(establishment);
        when(current.user()).thenReturn(user);
        controller = new DailyAgendaController(current, agenda,
                Clock.fixed(Instant.parse("2030-01-07T12:00:00Z"), ZoneId.of("America/Sao_Paulo")));
        when(agenda.day(7L, LocalDate.of(2030, 1, 7))).thenReturn(List.of());
        when(agenda.day(7L, LocalDate.of(2030, 1, 25))).thenReturn(List.of());
    }

    @Test
    void parsesBrazilianDateStrictlyAndRedirectsToExistingIsoQueryContract() {
        String result = controller.day(null, "25/01/2030", new ExtendedModelMap());

        assertThat(result).isEqualTo("redirect:/panel?date=2030-01-25#daily-agenda");
    }

    @Test
    void rejectsImpossibleAndNonPaddedBrazilianDatesWithFriendlyMessage() {
        for (String invalid : List.of("31/02/2030", "1/2/2030", "29/02/2029", "01/01/30")) {
            var model = new ExtendedModelMap();
            assertThat(controller.day(null, invalid, model)).isEqualTo("panel/daily-agenda");
            assertThat(model.get("dateInput")).isEqualTo(invalid);
            assertThat(model.get("dateError")).as("invalid input %s", invalid)
                    .isEqualTo("Digite uma data válida no formato DD/MM/AAAA, por exemplo 25/12/2026.");
        }
    }

    @Test
    void keepsExistingIsoDateQueryBehavior() {
        var selected = LocalDate.of(2030, 1, 25);
        var model = new ExtendedModelMap();

        assertThat(controller.day(selected, null, model)).isEqualTo("panel/daily-agenda");
        assertThat(model.get("selectedDate")).isEqualTo(selected);
        assertThat(model.get("dateInput")).isEqualTo("25/01/2030");
        verify(agenda).day(7L, selected);
    }
}
