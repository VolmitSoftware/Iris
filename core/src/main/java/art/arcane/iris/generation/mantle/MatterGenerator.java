package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.generation.concurrent.GenerationCores;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.cache.CacheKey;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import it.unimi.dsi.fastutil.longs.LongIterator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public interface MatterGenerator {
    MultiBurst DISPATCHER = MultiBurst.burst;
    ConcurrentHashMap<MatterTaskKey, MatterComponentTask> IN_FLIGHT_COMPONENTS = new ConcurrentHashMap<>();
    long COMPONENT_TASK_POLL_MS = 1000L;
    long COMPONENT_TASK_TIMEOUT_MS = Long.getLong("iris.mantle.componentTimeout", 120000L);

    Engine getEngine();

    Mantle<Matter> getMantle();

    int getRadius();

    int getRealRadius();

    List<MantlePass> getComponents();

    @ChunkCoordinates
    default void generateMatter(int x, int z, boolean multicore, ChunkContext context) {
        generateMatterPhase(x, z, multicore, context, MatterGenerationPhase.ALL);
    }

    @ChunkCoordinates
    default void generateTerrainMatter(int x, int z, boolean multicore, ChunkContext context) {
        generateMatterPhase(x, z, multicore, context, MatterGenerationPhase.TERRAIN);
    }

    @ChunkCoordinates
    default void generateContentMatter(int x, int z, boolean multicore, ChunkContext context) {
        generateMatterPhase(x, z, multicore, context, MatterGenerationPhase.CONTENT);
    }

    private void generateMatterPhase(int x, int z, boolean multicore, ChunkContext context,
                                     MatterGenerationPhase phase) {
        if (!getEngine().getDimension().isUseMantle()) {
            return;
        }
        IrisComplex complex = context == null ? null : context.getComplex();
        if (complex == null) {
            complex = getEngine().getComplex();
        }
        if (complex != null && !complex.allowsMantleChunkWrite(x, z)) {
            return;
        }
        generateMatterWindow(x, z, multicore, context, complex, phase);
    }

    private void generateMatterWindow(
            int x,
            int z,
            boolean multicore,
            ChunkContext context,
            IrisComplex complex,
            MatterGenerationPhase phase
    ) {

        MatterGenerationPlan generationPlan = resolveGenerationPlan(x, z, complex);
        MatterPassPlan[] passPlans = generationPlan.passPlans();
        if (passPlans.length == 0) {
            return;
        }
        int prefetchRadius = phasePrefetchRadius(passPlans, phase);
        List<MantleComponent> requiredComponents = enabledComponents();
        boolean terrainOnAccess = false;
        boolean shared = multicore || opensNewLand(passPlans, phase, x, z);

        try (MantleWriter writer = new MantleWriter(
                getEngine().getMantle(),
                getMantle(),
                x,
                z,
                prefetchRadius,
                generationPlan.writerAccessRadius(),
                shared)) {
            // Every task launched below writes through this writer. They must all be finished before
            // close() releases the cached chunks, even when a pass throws, or detached pool threads
            // write into released chunks.
            List<MatterComponentTask> outstandingTasks = null;
            List<DeferredComponent> deferredComponents = null;
            IrisEngine.GenerationRuntimeBinding generationRuntime = scopedGenerationRuntime();
            HandOver handOver = shared && !DISPATCHER.ownsCurrentThread() ? new HandOver() : null;

            try {
                for (MatterPassPlan passPlan : passPlans) {
                    List<ComponentReach> reaches = passPlan.reaches().stream().filter(reach -> phase.includes(reach.component())).toList();
                    if (reaches.isEmpty()) {
                        continue;
                    }
                    if (!terrainOnAccess && reaches.stream()
                            .anyMatch(reach -> reach.component().getGenerationPhase() == MatterGenerationPhase.CONTENT)) {
                        writer.requireTerrainOnAccess(terrainComponents(requiredComponents), context, complex);
                        terrainOnAccess = true;
                    }

                    // Every shared generation claims its components through the in-flight map.
                    // A caller outside the pool hands components to free workers and runs the rest; a
                    // pool thread runs them all. Either way a component another generation already
                    // owns is joined at the pass barrier instead of blocking on that chunk's lock
                    // before the caller's own remaining chunks are done.
                    if (shared && outstandingTasks == null) {
                        outstandingTasks = new ArrayList<>();
                    }

                    LongIterator passChunks = chunksOf(reaches);
                    while (passChunks.hasNext()) {
                        if (context != null) {
                            context.checkStopped();
                        }
                        long passChunk = passChunks.nextLong();
                        int passX = CacheKey.keyX(passChunk);
                        int passZ = CacheKey.keyZ(passChunk);
                        if (complex != null && !complex.allowsMantleChunkWrite(passX, passZ)) {
                            continue;
                        }

                        MantleChunk<Matter> chunk = writer.acquireChunk(passX, passZ);
                        if (chunk == null) {
                            throw new IllegalStateException("Mantle pass chunk " + passX + "," + passZ
                                    + " is outside the writer prepared at " + x + "," + z
                                    + " with radius " + generationPlan.writerAccessRadius());
                        }

                        if (chunk.isFlagged(MantleFlag.PLANNED)) {
                            continue;
                        }

                        for (ComponentReach reach : reaches) {
                            MantleComponent component = reach.component();
                            if (!reach.covers(passX, passZ) || chunk.isFlagged(component.getFlag())
                                    || !hasPrerequisites(chunk, component)) {
                                continue;
                            }
                            if (shared) {
                                outstandingTasks.add(runComponentAsync(
                                        chunk, component, writer, passX, passZ, context, handOver, generationRuntime));
                            } else if (!tryRunComponentInline(chunk, component, writer, passX, passZ, context)) {
                                if (deferredComponents == null) {
                                    deferredComponents = new ArrayList<>();
                                }
                                deferredComponents.add(new DeferredComponent(chunk, component, passX, passZ));
                            }
                        }
                    }

                    if (shared) {
                        runQueuedComponentTasks(outstandingTasks, generationRuntime);
                        awaitComponentTasks(outstandingTasks);
                    } else if (deferredComponents != null) {
                        runDeferredComponents(deferredComponents, writer, context);
                    }
                }

                if (phase == MatterGenerationPhase.TERRAIN) {
                    return;
                }
                LongIterator finished = chunksOf(lastReaches(passPlans));
                while (finished.hasNext()) {
                    long passChunk = finished.nextLong();
                    int passX = CacheKey.keyX(passChunk);
                    int passZ = CacheKey.keyZ(passChunk);
                    if (complex != null && !complex.allowsMantleChunkWrite(passX, passZ)) {
                        continue;
                    }
                    MantleChunk<Matter> chunk = writer.acquireChunk(passX, passZ);
                    if (hasCompletedComponents(chunk, requiredComponents)) {
                        chunk.flag(MantleFlag.PLANNED, true);
                    }
                }
            } finally {
                abandonComponentTasks(outstandingTasks, generationRuntime);
            }
        }
    }

    /**
     * Whether the chunk stands in land nobody generated yet. A step from finished land opens a row and a column of its
     * window at most. More than that is too much for one thread a player waits for.
     */
    private boolean opensNewLand(MatterPassPlan[] passPlans, MatterGenerationPhase phase, int x, int z) {
        for (MatterPassPlan passPlan : passPlans) {
            for (ComponentReach reach : passPlan.reaches()) {
                if (!phase.includes(reach.component())) {
                    continue;
                }
                int radius = passPlan.passChunkRadius();
                int step = 2 * (2 * radius + 1);
                int missing = 0;
                for (int chunkX = x - radius; chunkX <= x + radius; chunkX++) {
                    for (int chunkZ = z - radius; chunkZ <= z + radius; chunkZ++) {
                        if (!getMantle().hasLoadedFlag(chunkX, chunkZ, reach.component().getFlag()) && ++missing > step) {
                            return true;
                        }
                    }
                }
                return false;
            }
        }
        return false;
    }

    /** What the last pass reaches that has anything to do; a pack can switch the components of later ones off. */
    private static List<ComponentReach> lastReaches(MatterPassPlan[] passPlans) {
        for (int pass = passPlans.length - 1; pass >= 0; pass--) {
            if (!passPlans[pass].reaches().isEmpty()) {
                return passPlans[pass].reaches();
            }
        }
        return List.of();
    }

    /** Every chunk one of the reaches covers, once. */
    private static LongIterator chunksOf(List<ComponentReach> reaches) {
        List<ChunkArea> areas = new ArrayList<>();
        for (ComponentReach reach : reaches) {
            areas.addAll(reach.areas());
        }
        return new AreaChunks(areas);
    }

    private static boolean hasPrerequisites(MantleChunk<Matter> chunk, MantleComponent component) {
        for (MantleFlag prerequisite : component.getPrerequisiteFlags()) {
            if (!chunk.isFlagged(prerequisite)) {
                return false;
            }
        }
        return true;
    }

    private MatterGenerationPlan resolveGenerationPlan(int x, int z, IrisComplex complex) {
        List<MantlePass> passes = getComponents();
        MatterPassPlan[] plans = new MatterPassPlan[passes.size()];
        int accessBlockRadius = 0;
        // What has to be whole once all passes are done: the chunk itself.
        List<PassTarget> targets = List.of(new PassTarget(ChunkArea.around(x, z, 0), 0));
        // Carving, hydrology, objects, floating objects, structures: each overwrites or clears what the ones before it wrote,
        // so an earlier pass must be finished in every chunk a later one is busy in (its output) or writes into (its input).
        for (int passIndex = passes.size() - 1; passIndex >= 0; passIndex--) {
            int passOutputRadius = 0;
            int passInputRadius = 0;
            List<ComponentReach> reaches = new ArrayList<>();
            for (MantleComponent component : passes.get(passIndex).components()) {
                if (shouldGenerateComponent(component)) {
                    passOutputRadius = Math.max(passOutputRadius, component.getOutputRadius());
                    passInputRadius = Math.max(passInputRadius, component.getInputRadius());
                    reaches.add(new ComponentReach(component, new ArrayList<>()));
                }
            }
            List<PassTarget> earlierTargets = new ArrayList<>();
            int passChunkRadius = 0;
            for (PassTarget target : targets) {
                int busyOutputRadius = 0;
                int busyInputRadius = 0;
                for (ComponentReach reach : reaches) {
                    MantleComponent component = reach.component();
                    int outputRadius = component.getOutputRadius();
                    int inputRadius = component.getEagerInputRadius(component.getInputRadius());
                    ChunkArea area = target.area().grown(Math.ceilDiv(target.blocks() + outputRadius, 16));
                    reach.areas().add(area);
                    passChunkRadius = Math.max(passChunkRadius, area.radiusFrom(x, z));
                    ChunkArea busy = component.getBusyArea(area, complex);
                    if (area.equals(busy)) {
                        busyOutputRadius = Math.max(busyOutputRadius, outputRadius);
                        busyInputRadius = Math.max(busyInputRadius, inputRadius);
                    } else if (busy != null) {
                        earlierTargets.add(new PassTarget(busy, inputRadius));
                    }
                }
                earlierTargets.add(new PassTarget(target.area(), target.blocks() + busyOutputRadius + busyInputRadius));
            }
            plans[passIndex] = new MatterPassPlan(reaches, passChunkRadius);
            targets = earlierTargets;
            accessBlockRadius += passOutputRadius + passInputRadius;
        }
        return new MatterGenerationPlan(plans, Math.ceilDiv(accessBlockRadius, 16) * 2);
    }

    /** The square around the chunk that is loaded up front; what lies past it is loaded when a pass gets there. */
    private static int phasePrefetchRadius(MatterPassPlan[] passPlans, MatterGenerationPhase phase) {
        int radius = 0;
        for (MatterPassPlan passPlan : passPlans) {
            if (passPlan.passChunkRadius() > radius
                    && passPlan.reaches().stream().anyMatch(reach -> phase.includes(reach.component()))) {
                radius = passPlan.passChunkRadius();
            }
        }
        return radius;
    }

    private List<MantleComponent> enabledComponents() {
        List<MantleComponent> components = new ArrayList<>();
        for (MantlePass pass : getComponents()) {
            for (MantleComponent component : pass.components()) {
                if (shouldGenerateComponent(component)) {
                    components.add(component);
                }
            }
        }
        return List.copyOf(components);
    }

    private static List<MantleComponent> terrainComponents(List<MantleComponent> components) {
        List<MantleComponent> terrain = new ArrayList<>();
        for (MantleComponent component : components) {
            if (component.getGenerationPhase() == MatterGenerationPhase.TERRAIN) {
                terrain.add(component);
            }
        }
        return terrain;
    }

    private static boolean hasCompletedComponents(MantleChunk<Matter> chunk, List<MantleComponent> components) {
        for (MantleComponent component : components) {
            if (!chunk.isFlagged(component.getFlag())) {
                return false;
            }
        }
        return true;
    }

    private IrisEngine.GenerationRuntimeBinding scopedGenerationRuntime() {
        return getEngine() instanceof IrisEngine irisEngine && irisEngine.hasGenerationRuntimeScope()
                ? irisEngine.captureGenerationRuntimeBinding()
                : null;
    }

    private IrisEngine.GenerationRuntimeScope openGenerationRuntime(IrisEngine.GenerationRuntimeBinding binding) {
        if (binding == null || !(getEngine() instanceof IrisEngine irisEngine)) {
            return null;
        }
        return irisEngine.openGenerationRuntimeScope(binding);
    }

    default boolean shouldGenerateComponent(MantleComponent component) {
        if (!component.isEnabled()) {
            return false;
        }
        Engine engine = getEngine();
        EnginePlatformHooks hooks = engine.getPlatformHooks();
        return hooks == null || hooks.shouldGenerateMantleComponent(engine, component);
    }

    private MatterComponentTask runComponentAsync(
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context,
            HandOver handOver,
            IrisEngine.GenerationRuntimeBinding generationRuntime
    ) {
        MantleFlag flag = component.getFlag();
        MatterTaskKey key = new MatterTaskKey(getMantle(), chunkX, chunkZ, flag);
        MatterComponentTask running = IN_FLIGHT_COMPONENTS.get(key);
        if (running != null) {
            return running;
        }
        if (handOver != null) {
            // Before this one is claimed: others may wait for it while the held one runs here.
            handOver.passOn();
        }
        MatterComponentTask task = new MatterComponentTask(key);
        if (chunk.isFlagged(flag)) {
            task.finish(null);
            return task;
        }
        MatterComponentTask existing = IN_FLIGHT_COMPONENTS.putIfAbsent(key, task);
        if (existing != null) {
            return existing;
        }
        try {
            if (handOver == null) {
                // A pool thread runs its claim inline: a task queued behind pool threads that block
                // on unmanaged waits (structure builds, cache locks) could starve the whole pool.
                completeComponentTask(task, chunk, component, writer, chunkX, chunkZ, context, IrisContext.get());
                return task;
            }
            IrisContext callerContext = IrisContext.get();
            handOver.hold(task, () -> runComponentTask(
                    task, chunk, component, writer, chunkX, chunkZ, context, callerContext, generationRuntime), generationRuntime);
            return task;
        } catch (Throwable throwable) {
            task.cancel(throwable);
            throw throwable;
        }
    }

    private boolean tryRunComponentInline(
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context
    ) {
        MantleFlag flag = component.getFlag();
        if (!chunk.tryClaim(flag)) {
            return chunk.isFlagged(flag);
        }
        boolean generated = false;
        try {
            writer.withComponentPriority(component.getPriority(),
                    () -> MantleComponent.generate(component, writer, chunkX, chunkZ, context));
            generated = true;
        } finally {
            if (generated) {
                chunk.completeClaim(flag);
            } else {
                chunk.abandonClaim(flag);
            }
        }
        return true;
    }

    private void runDeferredComponents(List<DeferredComponent> deferredComponents, MantleWriter writer,
                                       ChunkContext context) {
        for (DeferredComponent deferred : deferredComponents) {
            runComponentInline(deferred.chunk(), deferred.component(), writer, deferred.chunkX(), deferred.chunkZ(),
                    context);
        }
        deferredComponents.clear();
    }

    private static void runQueuedComponentTasks(List<MatterComponentTask> tasks,
                                                IrisEngine.GenerationRuntimeBinding helperRuntime) {
        boolean interrupted = Thread.interrupted();
        try {
            for (int index = tasks.size() - 1; index >= 0; index--) {
                tasks.get(index).runIfQueued(helperRuntime);
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Pass barrier. Waits for every launched task, even if one of them failed, so that no task is
     * still writing through the writer once this returns. The first failure is rethrown.
     */
    private static void awaitComponentTasks(List<MatterComponentTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }

        Throwable failure = null;
        for (MatterComponentTask task : tasks) {
            try {
                awaitComponentTask(task);
            } catch (Throwable throwable) {
                if (failure == null) {
                    failure = throwable;
                } else if (failure != throwable) {
                    failure.addSuppressed(throwable);
                }
            }
        }
        tasks.clear();

        if (failure != null) {
            throw failure instanceof RuntimeException runtime ? runtime : new CompletionException(failure);
        }
    }

    /**
     * Drains tasks that never reached their pass barrier because the pass threw. The generation
     * attempt is already failing, so the wait itself is the point and failures are dropped rather
     * than masking the original throwable.
     */
    private static void abandonComponentTasks(List<MatterComponentTask> tasks,
                                              IrisEngine.GenerationRuntimeBinding helperRuntime) {
        if (tasks == null || tasks.isEmpty()) {
            return;
        }

        runQueuedComponentTasks(tasks, helperRuntime);
        try {
            awaitComponentTasks(tasks);
        } catch (Throwable ignored) {
        }
    }

    private static void awaitComponentTask(MatterComponentTask task) {
        CompletableFuture<Void> future = task.future;
        if (future.isDone() && !future.isCompletedExceptionally()) {
            return;
        }
        // The barrier already ran every queued task this thread may run. What is left is either running on another
        // thread or queued by an external caller that runs it at its own barrier, so no pool worker has to be freed.
        task.await(COMPONENT_TASK_TIMEOUT_MS);
    }

    private void completeComponentTask(
            MatterComponentTask task,
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context,
            IrisContext callerContext
    ) {
        rethrow(runComponentTask(task, chunk, component, writer, chunkX, chunkZ, context, callerContext, null));
    }

    private static void rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure != null) {
            throw new CompletionException(failure);
        }
    }

    private Throwable runComponentTask(
            MatterComponentTask task,
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context,
            IrisContext callerContext,
            IrisEngine.GenerationRuntimeBinding generationRuntime
    ) {
        if (!task.start()) {
            return null;
        }
        Throwable failure = null;
        try {
            runComponentWithContext(chunk, component, writer, chunkX, chunkZ, context, callerContext, generationRuntime);
        } catch (Throwable throwable) {
            failure = throwable;
        } finally {
            task.finish(failure);
        }
        return failure;
    }

    private void runComponentWithContext(
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context,
            IrisContext callerContext,
            IrisEngine.GenerationRuntimeBinding generationRuntime
    ) {
        if (callerContext == null && generationRuntime == null) {
            runComponentInline(chunk, component, writer, chunkX, chunkZ, context);
            return;
        }

        try (IrisEngine.GenerationRuntimeScope runtimeScope = openGenerationRuntime(generationRuntime);
             IrisContext.Scope contextScope = callerContext == null ? null : IrisContext.open(
                     callerContext.getEngine(),
                     callerContext.getGenerationSessionId(),
                     callerContext.getChunkContext())) {
            runComponentInline(chunk, component, writer, chunkX, chunkZ, context);
        }
    }

    private void runComponentInline(
            MantleChunk<Matter> chunk,
            MantleComponent component,
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            ChunkContext context
    ) {
        chunk.raiseFlagSuspend(component.getFlag(), () -> writer.withComponentPriority(
                component.getPriority(),
                () -> MantleComponent.generate(component, writer, chunkX, chunkZ, context)
        ));
    }

    final class MatterComponentTask {
        private final MatterTaskKey key;
        private final CompletableFuture<Void> future = new CompletableFuture<>();
        private volatile Future<?> submission;
        private volatile Runnable queuedWork;
        private volatile IrisEngine.GenerationRuntimeBinding queuedRuntime;
        private volatile Throwable failure;
        private boolean started;
        private boolean slowWarningIssued;
        private Thread runningThread;
        private long startedNanos;

        MatterComponentTask(MatterTaskKey key) {
            this.key = key;
        }

        synchronized boolean start() {
            if (started || future.isDone()) {
                return false;
            }
            started = true;
            runningThread = Thread.currentThread();
            startedNanos = System.nanoTime();
            return true;
        }

        synchronized boolean isStarted() {
            return started;
        }

        void queue(Runnable work, IrisEngine.GenerationRuntimeBinding runtime) {
            queuedRuntime = runtime;
            queuedWork = work;
        }

        void runIfQueued(IrisEngine.GenerationRuntimeBinding helperRuntime) {
            Runnable work = queuedWork;
            if (work != null && !future.isDone() && (helperRuntime == null || helperRuntime == queuedRuntime)) {
                work.run();
            }
        }

        synchronized void setSubmission(Future<?> submission) {
            this.submission = submission;
            if (failure != null) {
                submission.cancel(true);
            }
        }

        synchronized boolean cancel(Throwable cause) {
            if (future.isDone() || failure != null) {
                return false;
            }
            failure = cause;
            if (!started) {
                finish(null);
            }
            if (submission != null) {
                submission.cancel(true);
            }
            return true;
        }

        synchronized void finish(Throwable cause) {
            runningThread = null;
            if (failure == null) {
                failure = cause;
            } else if (cause != null && cause != failure) {
                failure.addSuppressed(cause);
            }
            IN_FLIGHT_COMPONENTS.remove(key, this);
            if (failure == null) {
                future.complete(null);
            } else {
                future.completeExceptionally(failure);
            }
        }

        void await(long timeoutMillis) {
            long start = System.nanoTime();
            // Timed CompletableFuture.get can also re-enter another chunk on a server worker.
            CountDownLatch finished = new CountDownLatch(1);
            future.whenComplete((value, error) -> finished.countDown());
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        if (GenerationCores.ofMachine().await(finished, COMPONENT_TASK_POLL_MS)) {
                            future.get();
                            return;
                        }
                        if (future.isDone() || failure != null) {
                            continue;
                        }
                        Future<?> submitted = submission;
                        boolean dropped = submitted != null && submitted.isDone() && !isStarted();
                        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                        if (dropped) {
                            IllegalStateException dispatchFailure = new IllegalStateException(
                                    "Mantle component " + key + " was dropped by the dispatcher");
                            if (cancel(dispatchFailure)) {
                                IrisLogging.reportError(dispatchFailure.getMessage(), dispatchFailure);
                            }
                        } else if (waited >= timeoutMillis) {
                            warnSlowComponent(waited);
                        }
                    } catch (InterruptedException interruption) {
                        // The writer must stay open until this task finishes.
                        interrupted = true;
                    } catch (ExecutionException executionFailure) {
                        Throwable cause = executionFailure.getCause();
                        throw new CompletionException(cause != null ? cause : executionFailure);
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        private void warnSlowComponent(long waited) {
            Thread worker;
            long runningMillis;
            synchronized (this) {
                if (slowWarningIssued || future.isDone() || failure != null) {
                    return;
                }
                slowWarningIssued = true;
                worker = runningThread;
                runningMillis = started ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) : 0L;
            }
            StringBuilder diagnostic = new StringBuilder("Mantle component ")
                    .append(key).append(" is still pending after ").append(waited)
                    .append("ms; waiting for completion. ");
            if (worker == null) {
                diagnostic.append("Task is queued for the dispatcher.");
            } else {
                diagnostic.append("Worker=").append(worker.getName())
                        .append(" state=").append(worker.getState())
                        .append(" runningForMs=").append(runningMillis);
                for (StackTraceElement frame : worker.getStackTrace()) {
                    diagnostic.append("\n\tat ").append(frame);
                }
            }
            IrisLogging.warn(diagnostic.toString());
        }
    }

    /**
     * Holds the newest component a thread claimed until it claims the next. The last one of a pass is never handed
     * over that way: its thread would only wait for it, so waking a worker for it gains nothing.
     */
    final class HandOver {
        private MatterComponentTask held;
        private volatile Throwable failure;

        void hold(MatterComponentTask task, Supplier<Throwable> work, IrisEngine.GenerationRuntimeBinding runtime) {
            task.queue(() -> {
                Throwable failed = work.get();
                if (failed != null) {
                    failure = failed;
                }
            }, runtime);
            held = task;
        }

        /** Gives the held component to a worker, or runs it here when none is free. */
        void passOn() {
            MatterComponentTask task = held;
            held = null;
            if (task != null && !task.future.isDone()) {
                if (DISPATCHER.canHelp()) {
                    submit(task);
                } else {
                    task.queuedWork.run();
                }
            }
            rethrow(failure);
        }

        private void submit(MatterComponentTask task) {
            try {
                task.setSubmission(DISPATCHER.submit(task.queuedWork));
            } catch (Throwable rejected) {
                task.cancel(rejected);
                throw rejected;
            }
        }
    }

    record DeferredComponent(MantleChunk<Matter> chunk, MantleComponent component, int chunkX, int chunkZ) {
    }

    /** The chunks one component runs in for one generated chunk. */
    record ComponentReach(MantleComponent component, List<ChunkArea> areas) {
        private boolean covers(int chunkX, int chunkZ) {
            for (ChunkArea area : areas) {
                if (area.contains(chunkX, chunkZ)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Where every pass still to be planned has to be done.
     *
     * @param blocks how far around the area too, for the passes planned already
     */
    record PassTarget(ChunkArea area, int blocks) {
    }

    /** @param passChunkRadius the ring around the generated chunk itself */
    record MatterPassPlan(List<ComponentReach> reaches, int passChunkRadius) {
    }

    record MatterGenerationPlan(MatterPassPlan[] passPlans, int writerAccessRadius) {
    }

    final class MatterTaskKey {
        private final Mantle<Matter> mantle;
        private final int chunkX;
        private final int chunkZ;
        private final MantleFlag flag;

        MatterTaskKey(Mantle<Matter> mantle, int chunkX, int chunkZ, MantleFlag flag) {
            this.mantle = mantle;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.flag = flag;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) {
                return true;
            }

            if (!(object instanceof MatterTaskKey other)) {
                return false;
            }

            return mantle == other.mantle
                    && chunkX == other.chunkX
                    && chunkZ == other.chunkZ
                    && flag.ordinal() == other.flag.ordinal();
        }

        @Override
        public int hashCode() {
            int result = System.identityHashCode(mantle);
            result = 31 * result + chunkX;
            result = 31 * result + chunkZ;
            result = 31 * result + flag.ordinal();
            return result;
        }

        @Override
        public String toString() {
            return flag.name() + " at " + chunkX + "," + chunkZ;
        }
    }
}
