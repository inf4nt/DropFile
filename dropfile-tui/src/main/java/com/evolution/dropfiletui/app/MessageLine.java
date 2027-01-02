package com.evolution.dropfiletui.app;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** One short text for 10 seconds. */
public class MessageLine {

    private static final Duration SHOWN = Duration.ofSeconds(10);

    private final Clock clock;

    private String message = "";

    private Instant until = Instant.EPOCH;

    public MessageLine(Clock clock) {
        this.clock = clock;
    }

    public void show(String message) {
        this.message = message;
        this.until = clock.instant().plus(SHOWN);
    }

    public String text() {
        return clock.instant().isBefore(until) ? message : "";
    }
}
