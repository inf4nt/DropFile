package com.evolution.dropfiletui.app;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Runs blocking work on platform daemon threads. Virtual threads would share the one carrier thread that the
 * launcher gives the JVM, and a blocking file call on Windows holds it.
 */
public class BackgroundTasks implements AutoCloseable {

    private final AtomicInteger counter = new AtomicInteger();

    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "dropfile-tui-background-" + counter.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });

    private volatile Consumer<Runnable> uiThread = action -> {
        throw new IllegalStateException("The UI thread is not connected");
    };

    public interface Task {

        void cancel();
    }

    /** @param uiThread runs an action on the UI thread */
    public void connect(Consumer<Runnable> uiThread) {
        this.uiThread = uiThread;
    }

    /** Exactly one of the two consumers runs on the UI thread, or none after cancel(). */
    public <T> Task run(Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onFailure) {
        AtomicBoolean cancelled = new AtomicBoolean();
        Future<?> future = executor.submit(() -> {
            T result;
            try {
                result = work.call();
            } catch (Throwable failure) {
                uiThread.accept(() -> {
                    if (!cancelled.get()) {
                        onFailure.accept(failure);
                    }
                });
                return;
            }
            uiThread.accept(() -> {
                if (!cancelled.get()) {
                    onSuccess.accept(result);
                }
            });
        });
        return () -> {
            cancelled.set(true);
            future.cancel(true);
        };
    }

    public void onUiThread(Runnable action) {
        uiThread.accept(action);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
