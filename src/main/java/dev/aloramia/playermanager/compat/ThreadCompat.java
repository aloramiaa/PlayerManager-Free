package dev.aloramia.playermanager.compat;

import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Uses virtual threads when the JVM offers them (Java 21+) and falls back to
 * daemon platform threads on Java 17, which Paper 1.20–1.20.4 can run on.
 */
public final class ThreadCompat {

    private ThreadCompat() {
    }

    public static ExecutorService newPerTaskExecutor(String namePrefix) {
        try {
            Method method = Executors.class.getMethod("newVirtualThreadPerTaskExecutor");
            Object value = method.invoke(null);
            if (value instanceof ExecutorService service) {
                return service;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Java 17: fall through to a daemon cached pool.
        }
        return Executors.newCachedThreadPool(daemonFactory(namePrefix));
    }

    public static ExecutorService newSingleThreadExecutor(String namePrefix) {
        ThreadFactory virtual = virtualThreadFactory(namePrefix);
        if (virtual != null) {
            return Executors.newSingleThreadExecutor(virtual);
        }
        return Executors.newSingleThreadExecutor(daemonFactory(namePrefix));
    }

    private static ThreadFactory virtualThreadFactory(String namePrefix) {
        try {
            Class<?> builderType = Class.forName("java.lang.Thread$Builder");
            Object builder = Thread.class.getMethod("ofVirtual").invoke(null);
            Object named = builderType.getMethod("name", String.class, long.class)
                    .invoke(builder, namePrefix, 0L);
            Object factory = builderType.getMethod("factory").invoke(named);
            if (factory instanceof ThreadFactory threadFactory) {
                return threadFactory;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Java 17: no virtual thread builder.
        }
        return null;
    }

    private static ThreadFactory daemonFactory(String namePrefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, namePrefix + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}
