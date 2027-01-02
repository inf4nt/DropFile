package com.evolution.dropfiletui.app;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AutoRefreshTest {

    private final BlockingQueue<Runnable> uiThread = new LinkedBlockingQueue<>();

    private final AtomicInteger loads = new AtomicInteger();

    private final List<Integer> shown = new ArrayList<>();

    private final Instant start = Instant.parse("2027-01-01T10:00:00Z");

    @Test
    void periodCountsFromTheEndOfALoadAndLoadsDoNotOverlap() throws Exception {
        try (BackgroundTasks tasks = new BackgroundTasks()) {
            tasks.connect(uiThread::add);
            AutoRefresh<Integer> refresh = new AutoRefresh<>(tasks, Duration.ofSeconds(1), loads::incrementAndGet,
                    shown::add, failure -> shown.add(-1));

            refresh.tick(start);
            refresh.tick(start.plusSeconds(5));
            uiThread.poll(5, TimeUnit.SECONDS).run();
            assertThat(shown).containsExactly(1);

            // the first tick after the end of the load starts the period
            refresh.tick(start.plusSeconds(6));
            refresh.tick(start.plusMillis(6_500));
            assertThat(uiThread.poll(200, TimeUnit.MILLISECONDS)).isNull();
            refresh.tick(start.plusSeconds(7));
            uiThread.poll(5, TimeUnit.SECONDS).run();
            assertThat(shown).containsExactly(1, 2);

            refresh.stop();
            refresh.tick(start.plusSeconds(60));
            assertThat(uiThread.poll(200, TimeUnit.MILLISECONDS)).isNull();
        }
    }
}
