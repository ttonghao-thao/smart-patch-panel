package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JumperUidTest {

    @Test
    void cardNumberIsTheTwelveDigitsBehindTheDtuPrefix() {
        assertThat(JumperUid.card("65C3A145751F5301")).isEqualTo("A145751F5301");
        assertThat(JumperUid.card("A145751F5301")).isEqualTo("A145751F5301");
        assertThat(JumperUid.card("65C3A145751F53")).isNull();
        assertThat(JumperUid.card(null)).isNull();
    }

    @Test
    void uidsMatchWhenTheirCardNumbersMatch() {
        assertThat(JumperUid.same("A145751F5301", "65C3A145751F5301")).isTrue();
        assertThat(JumperUid.same("FFFFA145751F5301", "65C3A145751F5301")).isTrue();
        assertThat(JumperUid.same("65C3A145751F5302", "65C3A145751F5301")).isFalse();
        assertThat(JumperUid.same(null, "65C3A145751F5301")).isFalse();
        assertThat(JumperUid.same("A145751F5301", null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000000000000000", "000000000000", "UNKNOWN", "65c3a145751f5301", " 65C3A145751F5301"})
    void rejectsValuesThatAreNotUppercaseNonZeroUids(String uid) {
        assertThat(JumperUid.isValid(uid)).isFalse();
        assertThat(JumperUid.card(uid)).isNull();
    }

    @Test
    void normalizeUppercasesAValidUid() {
        assertThat(JumperUid.normalize("a145751f5301")).isEqualTo("A145751F5301");
        assertThat(JumperUid.normalize(" 65c3a145751f5301 ")).isEqualTo("65C3A145751F5301");
        assertThat(JumperUid.normalize("UNKNOWN")).isNull();
        assertThat(JumperUid.normalize("0000000000000000")).isNull();
    }
}
