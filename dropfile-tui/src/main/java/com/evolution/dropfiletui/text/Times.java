package com.evolution.dropfiletui.text;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Times in the time zone of the machine. */
public class Times {

    private static final DateTimeFormatter MINUTES = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final DateTimeFormatter EXACT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx");

    public static String minutes(Instant instant) {
        return instant == null ? "" : MINUTES.format(instant.atZone(ZoneId.systemDefault()));
    }

    private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static String seconds(Instant instant) {
        return instant == null ? "" : SECONDS.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static String exact(Instant instant) {
        return instant == null ? "" : EXACT.format(instant.atZone(ZoneId.systemDefault()));
    }

    /** "9:41" or "expired" */
    public static String left(Instant until, Instant now) {
        if (until == null || now == null) {
            return "";
        }
        if (!until.isAfter(now)) {
            return "expired";
        }
        long seconds = Duration.between(now, until).plusMillis(999).toSeconds();
        return "%d:%02d".formatted(seconds / 60, seconds % 60);
    }
}
