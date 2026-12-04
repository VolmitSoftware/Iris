package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The per-activation resources a router hands out: a full generation runtime, or just the saved mantle of an
 * activation whose chunks are only read. Entries load once, are shared by lease, and are retired when idle; only
 * the default runtime stays cached. An activation never has a runtime and a saved mantle open at the same time.
 */
final class ActivationRuntimeCache {
    private final RouterActivity activity;
    private final IrisEngine engine;
    private final GenerationHistory history;
    private final ActivationRuntimeFactory runtimeFactory;
    private final LinkedHashMap<Long, RuntimeCacheEntry> bindings = new LinkedHashMap<>();
    private final Map<Long, RuntimeRetirement> retiringBindings = new LinkedHashMap<>();
    private final Map<Long, SavedMantleEntry> savedMantles = new LinkedHashMap<>();

    ActivationRuntimeCache(
            RouterActivity activity,
            IrisEngine engine,
            GenerationHistory history,
            ActivationRuntimeFactory runtimeFactory
    ) {
        this.activity = activity;
        this.engine = engine;
        this.history = history;
        this.runtimeFactory = runtimeFactory;
    }

    void installDefault(long activationId, IrisEngine.GenerationRuntimeBinding binding) {
        RuntimeCacheEntry entry = new RuntimeCacheEntry(activationId);
        entry.binding = binding;
        entry.defaultRuntime = true;
        bindings.put(activationId, entry);
    }

    void clearLocked() {
        bindings.clear();
    }

    RuntimeLease acquireRuntime(GenerationActivation activation, GenerationEpoch epoch) throws IOException {
        long activationId = activation.activationId();
        RuntimeCacheEntry entry;
        boolean loader = false;
        activity.lock();
        try {
            while (true) {
                awaitRetirementLocked(activationId);
                SavedMantleEntry saved = savedMantles.get(activationId);
                if (saved == null) {
                    break;
                }
                awaitSavedMantleChangeLocked(saved);
            }
            entry = bindings.get(activationId);
            if (entry == null) {
                entry = new RuntimeCacheEntry(activationId);
                entry.loading = true;
                bindings.put(activationId, entry);
                activity.loadStartedLocked();
                loader = true;
            }
            entry.leases++;
            if (!entry.loading && entry.loadFailure == null && entry.binding != null) {
                return new RuntimeLease(this, entry, entry.binding);
            }
        } finally {
            activity.unlock();
        }
        if (loader) {
            loadRuntime(entry, activation, epoch);
        }
        return awaitRuntime(entry, activationId);
    }

    /** Makes the leased runtime the one that stays cached and retires every other idle runtime. */
    void makeDefault(RuntimeLease lease) {
        List<RuntimeRetirement> retired;
        activity.lock();
        try {
            for (RuntimeCacheEntry entry : bindings.values()) {
                entry.defaultRuntime = entry == lease.entry;
            }
            retired = collectEvictionsLocked();
        } finally {
            activity.unlock();
        }
        retireBindings(retired);
    }

    SavedMantleAccess acquireSavedMantle(GenerationActivation activation, GenerationEpoch epoch) throws IOException {
        long activationId = activation.activationId();
        RuntimeCacheEntry runtime;
        SavedMantleEntry saved;
        boolean loader = false;
        activity.lock();
        try {
            saved = awaitSettledSavedMantleLocked(activationId);
            runtime = bindings.get(activationId);
            if (runtime != null) {
                runtime.leases++;
            } else {
                if (saved == null) {
                    saved = startSavedMantleLoadLocked(activationId);
                    loader = true;
                }
                saved.leases++;
            }
        } finally {
            activity.unlock();
        }
        if (runtime != null) {
            return accessThroughRuntime(runtime, activationId);
        }
        if (loader) {
            loadSavedMantle(saved, activation, epoch);
        }
        return awaitSavedMantle(saved);
    }

    CloseSnapshot detachAllLocked() {
        List<RuntimeRetirement> retired = new ArrayList<>(bindings.size());
        for (RuntimeCacheEntry entry : bindings.values()) {
            if (!entry.defaultRuntime && entry.binding != null) {
                retired.add(scheduleRetirementLocked(entry));
            }
        }
        bindings.clear();
        return new CloseSnapshot(retired, new ArrayList<>(savedMantles.values()));
    }

    Throwable releaseDetached(CloseSnapshot snapshot, Throwable failure) {
        Throwable collected = CleanupFailures.run(failure, () -> retireBindings(snapshot.retired()));
        for (SavedMantleEntry entry : snapshot.saved()) {
            collected = CleanupFailures.run(collected, () -> closeSavedMantle(entry));
        }
        activity.lock();
        try {
            retiringBindings.clear();
        } finally {
            activity.unlock();
        }
        return collected;
    }

    private void awaitRetirementLocked(long activationId) throws IOException {
        while (true) {
            activity.requireOpenLocked();
            RuntimeRetirement retirement = retiringBindings.get(activationId);
            if (retirement == null) {
                return;
            }
            if (retirement.failure != null) {
                throw new IOException("Generation runtime for activation " + activationId
                        + " could not retire safely.", retirement.failure);
            }
            try {
                activity.awaitChangeLocked();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while awaiting generation runtime retirement for activation "
                        + activationId + ".", interrupted);
            }
        }
    }

    private void loadRuntime(RuntimeCacheEntry entry, GenerationActivation activation, GenerationEpoch epoch) {
        IrisEngine.GenerationRuntimeBinding loaded = null;
        Throwable failure = null;
        boolean completed = false;
        try {
            loaded = Objects.requireNonNull(
                    runtimeFactory.load(engine, history, activation, epoch),
                    "activation runtime binding"
            );
            GenerationRuntimeContract.require(history, activation, epoch, loaded);
            completed = true;
        } catch (IOException | RuntimeException loadFailure) {
            failure = loadFailure;
            completed = true;
        } finally {
            if (!completed) {
                failure = abortedLoad("Generation runtime", entry.activationId);
            }
            if (failure != null && loaded != null) {
                IrisEngine.GenerationRuntimeBinding rejected = loaded;
                failure = CleanupFailures.run(failure, () -> engine.closeDetachedGenerationRuntime(rejected));
            }
            publishRuntime(entry, failure == null ? loaded : null, failure);
        }
    }

    private void publishRuntime(
            RuntimeCacheEntry entry,
            IrisEngine.GenerationRuntimeBinding binding,
            Throwable failure
    ) {
        activity.lock();
        try {
            entry.binding = binding;
            entry.loadFailure = failure;
            entry.loading = false;
            activity.loadFinishedLocked();
            if (failure != null && bindings.get(entry.activationId) == entry) {
                bindings.remove(entry.activationId);
            }
            activity.signalChangeLocked();
        } finally {
            activity.unlock();
        }
    }

    private RuntimeLease awaitRuntime(RuntimeCacheEntry entry, long activationId) throws IOException {
        IrisEngine.GenerationRuntimeBinding binding;
        Throwable failure;
        activity.lock();
        try {
            while (entry.loading) {
                try {
                    activity.awaitChangeLocked();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    entry.leases--;
                    activity.signalChangeLocked();
                    throw new IOException("Interrupted while loading generation runtime for activation "
                            + activationId + ".", interrupted);
                }
            }
            failure = entry.loadFailure;
            binding = entry.binding;
            if (failure != null || binding == null) {
                entry.leases--;
                activity.signalChangeLocked();
            }
        } finally {
            activity.unlock();
        }
        if (failure != null || binding == null) {
            throw HistoryFailures.propagate(failure == null
                            ? new IllegalStateException("Generation runtime load returned no binding.")
                            : failure,
                    "Unable to load generation runtime for activation " + activationId + ".");
        }
        return new RuntimeLease(this, entry, binding);
    }

    private void releaseRuntime(RuntimeCacheEntry entry) {
        List<RuntimeRetirement> retired;
        activity.lock();
        try {
            if (entry.leases <= 0) {
                throw new IllegalStateException("Generation runtime cache entry has no active lease.");
            }
            entry.leases--;
            retired = collectEvictionsLocked();
            activity.signalChangeLocked();
        } finally {
            activity.unlock();
        }
        retireBindings(retired);
    }

    private List<RuntimeRetirement> collectEvictionsLocked() {
        if (bindings.size() <= 1) {
            return List.of();
        }
        ArrayList<RuntimeRetirement> retired = new ArrayList<>();
        while (bindings.size() > 1) {
            RuntimeCacheEntry candidate = removeIdleEntryLocked();
            if (candidate == null) {
                break;
            }
            retired.add(scheduleRetirementLocked(candidate));
        }
        return retired;
    }

    private RuntimeCacheEntry removeIdleEntryLocked() {
        Iterator<Map.Entry<Long, RuntimeCacheEntry>> iterator = bindings.entrySet().iterator();
        while (iterator.hasNext()) {
            RuntimeCacheEntry entry = iterator.next().getValue();
            if (entry.defaultRuntime || entry.loading || entry.leases > 0 || entry.binding == null) {
                continue;
            }
            iterator.remove();
            return entry;
        }
        return null;
    }

    private RuntimeRetirement scheduleRetirementLocked(RuntimeCacheEntry entry) {
        RuntimeRetirement retirement = new RuntimeRetirement(entry.activationId, entry.binding);
        if (retiringBindings.putIfAbsent(entry.activationId, retirement) != null) {
            throw new IllegalStateException("Generation runtime already retiring for activation "
                    + entry.activationId + ".");
        }
        return retirement;
    }

    private void retireBindings(List<RuntimeRetirement> retired) {
        Throwable failure = null;
        for (RuntimeRetirement retirement : retired) {
            Throwable retirementFailure = CleanupFailures.run(null,
                    () -> engine.closeDetachedGenerationRuntime(retirement.binding));
            failure = CleanupFailures.append(failure, retirementFailure);
            activity.lock();
            try {
                retirement.failure = retirementFailure;
                if (retirementFailure == null) {
                    retiringBindings.remove(retirement.activationId, retirement);
                }
                activity.signalChangeLocked();
            } finally {
                activity.unlock();
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to retire cached generation runtimes.", failure);
        }
    }

    private SavedMantleEntry awaitSettledSavedMantleLocked(long activationId) throws IOException {
        while (true) {
            awaitRetirementLocked(activationId);
            SavedMantleEntry saved = savedMantles.get(activationId);
            if (saved == null || !saved.retiring) {
                return saved;
            }
            awaitSavedMantleChangeLocked(saved);
        }
    }

    private SavedMantleEntry startSavedMantleLoadLocked(long activationId) {
        SavedMantleEntry saved = new SavedMantleEntry(activationId);
        saved.loading = true;
        savedMantles.put(activationId, saved);
        activity.loadStartedLocked();
        return saved;
    }

    private SavedMantleAccess accessThroughRuntime(RuntimeCacheEntry runtime, long activationId) throws IOException {
        RuntimeLease lease = awaitRuntime(runtime, activationId);
        SavedMantleAccess access;
        boolean opened = false;
        try {
            try (IrisEngine.GenerationRuntimeScope ignored = engine.openGenerationRuntimeScope(lease.binding())) {
                access = new SavedMantleAccess(engine.getMantle().getMantle(), engine.getData(), lease::close);
            }
            opened = true;
        } finally {
            if (!opened) {
                lease.close();
            }
        }
        return access;
    }

    private SavedMantleAccess awaitSavedMantle(SavedMantleEntry entry) throws IOException {
        activity.lock();
        try {
            while (entry.loading) {
                try {
                    activity.awaitChangeLocked();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    entry.leases--;
                    activity.signalChangeLocked();
                    throw new IOException("Interrupted while loading saved mantle for activation " + entry.activationId + ".", failure);
                }
            }
            if (entry.failure != null) {
                entry.leases--;
                throw HistoryFailures.propagate(entry.failure, "Unable to load saved mantle for activation " + entry.activationId + ".");
            }
            return new SavedMantleAccess(entry.mantle, entry.data, () -> releaseSavedMantle(entry));
        } finally {
            activity.unlock();
        }
    }

    private void loadSavedMantle(SavedMantleEntry entry, GenerationActivation activation, GenerationEpoch epoch) {
        IrisData data = null;
        Mantle<Matter> mantle = null;
        Throwable failure = null;
        boolean completed = false;
        try {
            data = IrisData.openRuntime(history.packRoot(activation.activationId()).toFile());
            data.bindGenerationRegistryContract(epoch.registryContract());
            data.registerEngine(engine);
            IrisData savedData = data;
            mantle = IrisEngineMantle.createMantle(engine, history.paths().activationMantleRoot(activation.activationId()), () -> savedData);
            completed = true;
        } catch (IOException | RuntimeException loadFailure) {
            failure = loadFailure;
            completed = true;
        } finally {
            if (!completed) {
                failure = abortedLoad("Saved mantle", entry.activationId);
            }
            if (failure != null && data != null) {
                failure = discardSavedData(failure, data);
            }
            publishSavedMantle(entry, data, mantle, failure);
        }
    }

    private Throwable discardSavedData(Throwable failure, IrisData data) {
        return CleanupFailures.run(failure, () -> {
            data.unregisterEngine(engine);
            data.close();
        });
    }

    private void publishSavedMantle(SavedMantleEntry entry, IrisData data, Mantle<Matter> mantle, Throwable failure) {
        activity.lock();
        try {
            entry.data = data;
            entry.mantle = mantle;
            entry.failure = failure;
            entry.loading = false;
            activity.loadFinishedLocked();
            if (failure != null) {
                savedMantles.remove(entry.activationId, entry);
            }
            activity.signalChangeLocked();
        } finally {
            activity.unlock();
        }
    }

    private void releaseSavedMantle(SavedMantleEntry entry) {
        activity.lock();
        try {
            if (entry.leases <= 0) {
                throw new IllegalStateException("Saved mantle has no active lease.");
            }
            entry.leases--;
            if (entry.leases > 0) {
                return;
            }
            entry.retiring = true;
        } finally {
            activity.unlock();
        }
        closeSavedMantle(entry);
    }

    private void closeSavedMantle(SavedMantleEntry entry) {
        Throwable failure = CleanupFailures.run(null, () -> {
            entry.mantle.close();
            entry.data.unregisterEngine(engine);
            entry.data.close();
        });
        activity.lock();
        try {
            entry.failure = failure;
            if (failure == null) {
                savedMantles.remove(entry.activationId, entry);
            }
            activity.signalChangeLocked();
        } finally {
            activity.unlock();
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to close saved mantle for activation " + entry.activationId + ".", failure);
        }
    }

    private void awaitSavedMantleChangeLocked(SavedMantleEntry entry) throws IOException {
        if (entry.failure != null) {
            throw HistoryFailures.propagate(entry.failure, "Saved mantle for activation " + entry.activationId + " is unavailable.");
        }
        activity.requireOpenLocked();
        try {
            activity.awaitChangeLocked();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while awaiting saved mantle for activation " + entry.activationId + ".", failure);
        }
    }

    private static IllegalStateException abortedLoad(String resource, long activationId) {
        return new IllegalStateException(resource + " load for activation " + activationId + " did not complete.");
    }

    record SavedMantleAccess(Mantle<Matter> mantle, IrisData data, Runnable release) {
    }

    record CloseSnapshot(List<RuntimeRetirement> retired, List<SavedMantleEntry> saved) {
    }

    static final class RuntimeLease implements AutoCloseable {
        private final ActivationRuntimeCache cache;
        private final RuntimeCacheEntry entry;
        private final IrisEngine.GenerationRuntimeBinding binding;
        private boolean closed;

        private RuntimeLease(
                ActivationRuntimeCache cache,
                RuntimeCacheEntry entry,
                IrisEngine.GenerationRuntimeBinding binding
        ) {
            this.cache = cache;
            this.entry = entry;
            this.binding = binding;
        }

        IrisEngine.GenerationRuntimeBinding binding() {
            return binding;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            cache.releaseRuntime(entry);
        }
    }

    private static final class RuntimeCacheEntry {
        private final long activationId;
        private IrisEngine.GenerationRuntimeBinding binding;
        private Throwable loadFailure;
        private int leases;
        private boolean loading;
        private boolean defaultRuntime;

        private RuntimeCacheEntry(long activationId) {
            this.activationId = activationId;
        }
    }

    private static final class RuntimeRetirement {
        private final long activationId;
        private final IrisEngine.GenerationRuntimeBinding binding;
        private Throwable failure;

        private RuntimeRetirement(long activationId, IrisEngine.GenerationRuntimeBinding binding) {
            this.activationId = activationId;
            this.binding = binding;
        }
    }

    private static final class SavedMantleEntry {
        private final long activationId;
        private IrisData data;
        private Mantle<Matter> mantle;
        private Throwable failure;
        private int leases;
        private boolean loading;
        private boolean retiring;

        private SavedMantleEntry(long activationId) {
            this.activationId = activationId;
        }
    }
}
