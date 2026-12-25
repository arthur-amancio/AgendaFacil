package br.com.agendafacilpro.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class RuntimeEnvironmentValidatorTest {

    @Test
    void defaultsToLegacyAndAcceptsUnknownIpMode() {
        assertThatCode(() -> RuntimeEnvironmentValidator.validate(new MockEnvironment())).doesNotThrowAnyException();
        assertThatCode(() -> RuntimeEnvironmentValidator.validate(new MockEnvironment()
                .withProperty("app.booking-ip-mode", "UNKNOWN"))).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnrecognizedIpModeAtStartup() {
        for (String value : new String[]{"UNKNOWN ", " UNKNOWN", " ", "", "FORWARDED_HEADER"}) {
            assertThatThrownBy(() -> RuntimeEnvironmentValidator.validate(new MockEnvironment()
                .withProperty("app.booking-ip-mode", value)))
                .hasMessageContaining("LEGACY_REMOTE_ADDR ou UNKNOWN");
        }
    }
}
