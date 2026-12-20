package art.arcane.iris.integration;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** One deadline per pack, shared by startup and any Studio requests during registration. */
public final class ProviderWait {
    public static final long TIMEOUT_SECONDS = 120;
    private final Map<String, CompletableFuture<Void>> waiting = new HashMap<>();
    private final long timeoutMillis;

    public ProviderWait() {
        this(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
    }

    ProviderWait(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
    }

    public synchronized boolean defer(String pack, Runnable expired) {
        CompletableFuture<Void> current = waiting.get(pack);
        if (current != null) {
            return !current.isDone();
        }
        CompletableFuture<Void> ready = new CompletableFuture<>();
        waiting.put(pack, ready);
        ready.orTimeout(timeoutMillis, TimeUnit.MILLISECONDS).whenComplete((ignored, error) -> {
            if (error instanceof java.util.concurrent.TimeoutException) {
                expired.run();
            }
        });
        return true;
    }

    public synchronized CompletableFuture<Void> pending(String pack) {
        CompletableFuture<Void> current = waiting.get(pack);
        return current == null || current.isDone() ? null : current.copy();
    }

    public synchronized void validated(String pack) {
        CompletableFuture<Void> current = waiting.remove(pack);
        if (current != null) {
            current.complete(null);
        }
    }

    public synchronized void clear() {
        waiting.values().forEach(current -> current.cancel(false));
        waiting.clear();
    }
}
