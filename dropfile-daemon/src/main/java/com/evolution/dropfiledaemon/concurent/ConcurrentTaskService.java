package com.evolution.dropfiledaemon.concurent;

import com.evolution.dropfile.common.concurrent.CallableCancelable;
import com.evolution.dropfile.common.ThrowableUtils;
import com.evolution.dropfile.common.function.InterruptibleVoidCallable;
import com.evolution.dropfile.common.function.VoidCallable;
import com.evolution.dropfiledaemon.configuration.DaemonApplicationProperties;
import jakarta.annotation.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

@Component
public class ConcurrentTaskService {

    private final ExecutorService executorService;

    private final ExecutorService downloadProcedureExecutorService;

    private final int downloadProcedureWindowSize;

    @Autowired
    public ConcurrentTaskService(DaemonApplicationProperties daemonApplicationProperties) {
        this(daemonApplicationProperties.daemonDownloadProcedureThreadSize);
    }

    public ConcurrentTaskService(int downloadProcedureThreadSize) {
        this.executorService = Executors.newVirtualThreadPerTaskExecutor();
        this.downloadProcedureExecutorService = Executors.newFixedThreadPool(downloadProcedureThreadSize, Thread.ofVirtual().factory());
        this.downloadProcedureWindowSize = downloadProcedureThreadSize;
    }

    @EventListener(ContextClosedEvent.class)
    public void close() {
        executorService.shutdownNow();
        downloadProcedureExecutorService.shutdownNow();
    }

    /**
     * Runs {@code tasksSize} tasks on the shared download pool. The task with the given index is requested from
     * {@code taskFactory} only when it is about to be queued: the indexes go in ascending order, once each,
     * from the calling thread. At most {@code downloadProcedureWindowSize} tasks of one call are queued or
     * running at any moment, so one huge download neither holds an object per chunk nor fills the shared FIFO
     * queue, and the other downloads do not wait for all of its tasks.
     */
    public void executeFailFastDownloadProcedure(int tasksSize,
                                                 Function<Integer, VoidCallable> taskFactory) throws ExecutionException {
        if (tasksSize <= 0) {
            return;
        }

        CountDownLatch countDownLatch = new CountDownLatch(tasksSize);
        CompletionService<Void> completionService = new ExecutorCompletionService<>(downloadProcedureExecutorService);
        Map<Future<Void>, CallableCancelable<Void>> inFlight = new IdentityHashMap<>();

        int taken = 0;
        int completed = 0;
        ExecutionException executionException = null;

        while (executionException == null && completed < tasksSize) {
            while (executionException == null && taken < tasksSize && inFlight.size() < downloadProcedureWindowSize) {
                CallableCancelable<Void> callable;
                try {
                    callable = new CallableCancelable<>(
                            taskFactory.apply(taken).toCallable(),
                            new CallableCancelable.SingleActionCountDownLatchCallableCancelableMiddleware(
                                    countDownLatch
                            )
                    );
                } catch (RuntimeException e) {
                    executionException = new ExecutionException(e.getMessage(), e);
                    break;
                }
                taken++;
                try {
                    inFlight.put(completionService.submit(callable), callable);
                } catch (RuntimeException e) {
                    callable.cancel();
                    executionException = new ExecutionException(e.getMessage(), e);
                }
            }

            if (executionException != null) {
                break;
            }

            try {
                Future<Void> future = completionService.take();
                inFlight.remove(future);
                completed++;
                future.get();
            } catch (InterruptedException e) {
                executionException = new ExecutionException(e.getMessage(), e);
            } catch (ExecutionException e) {
                executionException = e;
            } catch (CancellationException _) {

            }
        }

        if (executionException != null) {
            inFlight.keySet().forEach(it -> it.cancel(true));
            inFlight.values().forEach(it -> it.cancel());
            for (int i = taken; i < tasksSize; i++) {
                countDownLatch.countDown();
            }
        }

        List<InterruptedException> interruptedExceptions = awaitUninterruptibly(() -> countDownLatch.await());
        ExecutionException result = buildExecutionException(executionException, interruptedExceptions);
        if (result != null) {
            if (ThrowableUtils.checkThrowable(executionException, InterruptedException.class)) {
                Thread.currentThread().interrupt();
            }
            throw result;
        }
    }


    public <V> V invokeAny(Collection<Callable<V>> callables, Duration timeout) throws ExecutionException {
        Objects.requireNonNull(timeout, "timeout must not be null");

        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("timeout must be positive");
        }

        if (CollectionUtils.isEmpty(callables)) {
            throw new IllegalArgumentException();
        }

        CountDownLatch countDownLatch = new CountDownLatch(callables.size());

        List<CallableCancelable<V>> callableCancelableList = callables.stream()
                .map(it -> new CallableCancelable<>(
                        it,
                        new CallableCancelable.SingleActionCountDownLatchCallableCancelableMiddleware(
                                countDownLatch
                        )
                ))
                .toList();

        V result = null;
        ExecutionException executionException = null;
        boolean interrupted = false;
        List<InterruptedException> interruptedExceptions;

        try {
            result = executorService.invokeAny(
                    callableCancelableList,
                    timeout.toNanos(),
                    TimeUnit.NANOSECONDS
            );
        } catch (ExecutionException e) {
            executionException = e;
        } catch (Throwable t) {
            interrupted = t instanceof InterruptedException;
            executionException = new ExecutionException(t.getMessage(), t);
        } finally {
            callableCancelableList.forEach(it -> it.cancel());
            interruptedExceptions = awaitUninterruptibly(() -> countDownLatch.await());
        }

        if (!interruptedExceptions.isEmpty()) {
            interrupted = true;

            if (executionException == null) {
                executionException = new ExecutionException(
                        "Operation was interrupted while waiting for tasks to finish",
                        interruptedExceptions.getFirst()
                );
            } else {
                executionException.addSuppressed(interruptedExceptions.getFirst());
            }
        }

        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        if (executionException != null) {
            throw executionException;
        }

        return result;
    }

    public List<InterruptedException> awaitUninterruptibly(InterruptibleVoidCallable interruptibleVoidCallable) {
        List<InterruptedException> exceptions = new ArrayList<>();

        while (true) {
            try {
                interruptibleVoidCallable.call();
                return exceptions;
            } catch (InterruptedException e) {
                exceptions.add(e);
            }
        }
    }

    @Nullable
    private ExecutionException buildExecutionException(@Nullable ExecutionException executionException, List<? extends Throwable> suppressed) {
        ExecutionException result = executionException;
        List<Throwable> suppressedList = new ArrayList<>();
        if (result == null) {
            if (CollectionUtils.isEmpty(suppressed)) {
                return null;
            }
            Throwable first = suppressed.getFirst();
            suppressedList.addAll(suppressed.subList(1, suppressed.size()));
            result = new ExecutionException(first.getMessage(), first);
        } else {
            suppressedList.addAll(suppressed);
        }
        for (Throwable suppressedThrowable : suppressedList) {
            result.addSuppressed(suppressedThrowable);
        }
        return result;
    }
}
