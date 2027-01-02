package com.evolution.dropfiletui.app;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Loads the same data again and again. Loads never overlap: the period counts from the end of one. */
public class AutoRefresh<T> {

    private final BackgroundTasks tasks;

    private final Duration period;

    private final Callable<T> load;

    private final Consumer<T> onLoaded;

    private final Consumer<Throwable> onFailed;

    private BackgroundTasks.Task running;

    private Instant now = Instant.EPOCH;

    private Instant nextAt = Instant.EPOCH;

    private boolean ended;

    private boolean stopped;

    public AutoRefresh(BackgroundTasks tasks, Duration period, Callable<T> load, Consumer<T> onLoaded,
                       Consumer<Throwable> onFailed) {
        this.tasks = tasks;
        this.period = period;
        this.load = load;
        this.onLoaded = onLoaded;
        this.onFailed = onFailed;
    }

    /** Starts a load when none runs and the period is over. */
    public void tick(Instant instant) {
        now = instant;
        if (stopped || running != null) {
            return;
        }
        if (ended) {
            ended = false;
            nextAt = instant.plus(period);
        }
        if (!instant.isBefore(nextAt)) {
            start();
        }
    }

    /** The time of the last tick. */
    public Instant now() {
        return now;
    }

    public void refreshNow() {
        cancel();
        if (!stopped) {
            start();
        }
    }

    public void stop() {
        stopped = true;
        cancel();
    }

    private void cancel() {
        if (running != null) {
            running.cancel();
            running = null;
        }
        ended = false;
    }

    private void start() {
        running = tasks.run(load, result -> {
            finish();
            onLoaded.accept(result);
        }, failure -> {
            finish();
            onFailed.accept(failure);
        });
    }

    private void finish() {
        running = null;
        ended = true;
    }
}
