package io.github.arnold1307.rulewright.test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.*;
import org.springframework.util.ClassUtils;

/** Runs attempts on a separate thread so that an endless loop does not hang the test. */
final class TimeLimit implements AutoCloseable {
    static class Exceeded extends RuntimeException {
        Exceeded(int seconds, StackTraceElement[] location) {
            super("not finished after " + seconds + " s, last seen in " + Arrays.stream(location)
                    .filter(s -> !s.getClassName().startsWith("java.") && !s.getClassName().startsWith("jdk."))
                    .findFirst().map(Object::toString).orElse("?"));
            setStackTrace(location);
        }
    }

    private static final String SECURITY = "org.springframework.security.core.context.SecurityContextHolder";
    private final int seconds;
    private volatile Thread thread;
    private final ExecutorService executor;

    TimeLimit(int seconds) {
        this.seconds = seconds;
        executor = seconds <= 0 ? null : Executors.newSingleThreadExecutor(r -> {
            thread = new Thread(r, "contract-test");
            thread.setDaemon(true);
            return thread;
        });
        if (executor != null) propagateLogin();
    }

    void run(Runnable r) {
        if (executor == null) { r.run(); return; }
        Future<?> f = executor.submit(r);
        try { f.get(seconds, TimeUnit.SECONDS); }
        catch (TimeoutException e) {
            var location = thread.getStackTrace();
            f.cancel(true);
            throw new Exceeded(seconds, location);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException x) throw x;
            if (e.getCause() instanceof Error x) throw x;
            throw new IllegalStateException(e.getCause());
        }
    }

    /** The login from @WithMockUser is bound to the thread and must apply to the attempts too. */
    private void propagateLogin() {
        if (!ClassUtils.isPresent(SECURITY, getClass().getClassLoader())) return;
        try {
            Class<?> h = ClassUtils.forName(SECURITY, getClass().getClassLoader());
            Object context = h.getMethod("getContext").invoke(null);
            Method set = Arrays.stream(h.getMethods()).filter(m -> m.getName().equals("setContext")).findFirst().orElseThrow();
            executor.submit(() -> set.invoke(null, context)).get();
        } catch (Exception e) { throw new IllegalStateException("Cannot propagate the login; set timeoutSeconds = 0", e); }
    }

    @Override public void close() { if (executor != null) executor.shutdownNow(); }
}
