package com.evolution.dropfilecli.util;

import java.util.concurrent.atomic.AtomicBoolean;

public class Spinner {

    private static final ProgressIndicator PROGRESS_INDICATOR = new ProgressIndicator("Processing");

    private static final AtomicBoolean EXECUTING = new AtomicBoolean(false);

    private static Thread SPINNER_THREAD;

    public synchronized static void start() {
        if (!EXECUTING.compareAndSet(false, true)) {
            return;
        }

        SPINNER_THREAD = Thread.ofVirtual().start(() -> {
            try {
                while (EXECUTING.get() && !Thread.currentThread().isInterrupted()) {
                    String progressIndicator = PROGRESS_INDICATOR.getProgressIndicator();

                    if (EXECUTING.get() && !Thread.currentThread().isInterrupted()) {
                        System.err.print("\r" + progressIndicator);
                        System.err.flush();
                    }

                    Thread.sleep(200);
                }
            } catch (InterruptedException _) {

            }
        });
    }

    public synchronized static void stop() {
        if (!EXECUTING.compareAndSet(true, false)) {
            return;
        }
        if (SPINNER_THREAD != null) {
            SPINNER_THREAD.interrupt();
        }
        System.err.print("\r\u001b[K");
        System.err.flush();
    }
}
