package com.evolution.dropfiletui.app;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class BackgroundTasksTest {

    private final BlockingQueue<Runnable> uiThread = new LinkedBlockingQueue<>();

    private final List<String> calls = new ArrayList<>();

    @Test
    void resultComesToTheUiThread() throws Exception {
        try (BackgroundTasks tasks = new BackgroundTasks()) {
            tasks.connect(uiThread::add);
            tasks.run(() -> Thread.currentThread().getName(), calls::add, failure -> calls.add("failed"));
            uiThread.poll(5, TimeUnit.SECONDS).run();
            assertThat(calls).singleElement().asString().startsWith("dropfile-tui-background");
        }
    }

    @Test
    void failureComesToTheUiThread() throws Exception {
        try (BackgroundTasks tasks = new BackgroundTasks()) {
            tasks.connect(uiThread::add);
            tasks.run(() -> {
                throw new IllegalStateException("no");
            }, result -> calls.add("done"), failure -> calls.add(failure.getMessage()));
            uiThread.poll(5, TimeUnit.SECONDS).run();
            assertThat(calls).containsExactly("no");
        }
    }

    @Test
    void afterCancelNothingRuns() throws Exception {
        try (BackgroundTasks tasks = new BackgroundTasks()) {
            tasks.connect(uiThread::add);
            CountDownLatch started = new CountDownLatch(1);
            BackgroundTasks.Task task = tasks.run(() -> {
                started.countDown();
                Thread.sleep(10_000);
                return "late";
            }, calls::add, failure -> calls.add("failed"));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            task.cancel();
            uiThread.poll(5, TimeUnit.SECONDS).run();
            assertThat(calls).isEmpty();
        }
    }
}
