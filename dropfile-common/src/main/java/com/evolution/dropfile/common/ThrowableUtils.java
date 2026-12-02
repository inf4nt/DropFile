package com.evolution.dropfile.common;

import jakarta.annotation.Nullable;

import java.io.IOException;
import java.util.*;
import java.util.function.Function;

public class ThrowableUtils {

    @Nullable
    public static <T extends Throwable> T aggregateSingleThrowable(@Nullable Collection<? extends Throwable> exceptions, Function<Throwable, T> exceptionMapper) {
        Objects.requireNonNull(exceptionMapper);
        if (exceptions == null || exceptions.isEmpty()) {
            return null;
        }

        Throwable first = exceptions.iterator().next();
        for (Throwable throwable : exceptions) {
            if (throwable != first) {
                first.addSuppressed(throwable);
            }
        }

        return exceptionMapper.apply(first);
    }

    public static IOException rethrowIOException(Throwable throwable) throws IOException {
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (throwable instanceof IOException ioException) {
            throw ioException;
        }

        return new IOException(throwable.getMessage(), throwable);
    }

    public static RuntimeException rethrowRuntimeException(Throwable throwable) {
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new RuntimeException(throwable.getMessage(), throwable);
    }

    @SafeVarargs
    public static boolean checkThrowable(Throwable throwable,
                                         Class<? extends Throwable>... lookFor) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> queue = new ArrayDeque<>();
        queue.add(throwable);

        while (!queue.isEmpty()) {
            Throwable current = queue.poll();

            if (current == null || !visited.add(current)) {
                continue;
            }

            for (Class<? extends Throwable> targetClass : lookFor) {
                if (targetClass.isInstance(current)) {
                    return true;
                }
            }

            if (current.getCause() != null) {
                queue.add(current.getCause());
            }

            Throwable[] suppressed = current.getSuppressed();
            if (suppressed != null) {
                for (Throwable sup : suppressed) {
                    if (sup != null) {
                        queue.add(sup);
                    }
                }
            }
        }

        return false;
    }
}
