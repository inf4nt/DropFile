package com.evolution.dropfiletui.text;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TimesTest {

    @Test
    void timeLeftIsRoundedUpAndExpired() {
        Instant now = Instant.parse("2027-01-01T10:00:00Z");
        assertThat(Times.left(now.plusSeconds(581), now)).isEqualTo("9:41");
        assertThat(Times.left(now.plusMillis(1), now)).isEqualTo("0:01");
        assertThat(Times.left(now, now)).isEqualTo("expired");
        assertThat(Times.left(null, now)).isEmpty();
    }

    @Test
    void timesAreShownInTheZoneOfTheMachine() {
        assertThat(Times.minutes(Instant.parse("2027-01-01T10:00:00Z"))).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}");
        assertThat(Times.exact(Instant.parse("2027-01-01T10:00:00Z"))).matches(".*:\\d{2} [+-]\\d{2}:\\d{2}");
    }
}
