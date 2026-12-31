package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.mantle.IrisStructureComponent;
import art.arcane.iris.generation.mantle.MantleComponent;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class IrisEngineStructureLookAheadTest {
    private static final ChunkArea REGION = new ChunkArea(0, 0, 31, 31);

    private final EngineBackgroundTasks tasks = new EngineBackgroundTasks();
    private final GenerationSessionManager sessions = new GenerationSessionManager();
    private IrisEngine.GenerationRuntimeBinding binding;
    private final AtomicReference<Callable<Void>> queued = new AtomicReference<>();
    private final AtomicInteger answered = new AtomicInteger();
    private final AtomicBoolean closing = new AtomicBoolean();

    @Test
    public void whatTheStructuresLeaveOpenIsAnsweredInTheRuntimeOfTheEngine() throws Exception {
        tasks.openBackgroundTaskAdmission();
        IrisEngine engine = engine(() -> {
        });
        try (MockedStatic<J> scheduler = scheduler()) {
            CompletableFuture<Void> prepared = engine.prepareStructures(REGION, () -> true);
            assertFalse(prepared.isDone());
            queued.get().call();
            assertTrue(prepared.isDone() && !prepared.isCompletedExceptionally());
        }
        assertEquals(2, answered.get());
        assertEquals(0, sessions.activeLeases());
    }

    @Test
    public void theGroundAroundTheRegionIsLookedAtToo() throws Exception {
        tasks.openBackgroundTaskAdmission();
        List<ChunkArea> planned = new ArrayList<>();
        IrisEngine engine = engine(() -> {
        });
        when(engine.getMantle().getStructureQueryRadius()).thenReturn(3);
        IrisStructureComponent structures = (IrisStructureComponent) engine.getMantle().getRegisteredComponents().get(ReservedFlag.JIGSAW);
        doAnswer(call -> planned.add(call.getArgument(0))).when(structures).plan(any(), any());
        try (MockedStatic<J> scheduler = scheduler()) {
            engine.prepareStructures(REGION, () -> true);
            queued.get().call();
        }
        assertEquals(List.of(REGION.grown(3)), planned);
    }

    @Test
    public void nothingMoreIsAnsweredOnceTheSessionEnds() throws Exception {
        tasks.openBackgroundTaskAdmission();
        IrisEngine engine = engine(() -> {
            try {
                sessions.sealAndAwait("hotload", 0L);
            } catch (GenerationSessionException stillLeased) {
                // The look-ahead holds the lease.
            }
        });
        try (MockedStatic<J> scheduler = scheduler()) {
            CompletableFuture<Void> prepared = engine.prepareStructures(REGION, () -> true);
            queued.get().call();
            assertTrue(prepared.isDone() && !prepared.isCompletedExceptionally());
            CompletableFuture<Void> refused = engine.prepareStructures(REGION, () -> true);
            queued.get().call();
            assertTrue(refused.isDone() && !refused.isCompletedExceptionally());
        }
        assertEquals(0, answered.get());
        assertEquals(0, sessions.activeLeases());
    }

    @Test
    public void nothingMoreIsAnsweredForChunksNobodyWants() throws Exception {
        tasks.openBackgroundTaskAdmission();
        IrisEngine engine = engine(() -> {
        });
        try (MockedStatic<J> scheduler = scheduler()) {
            CompletableFuture<Void> prepared = engine.prepareStructures(REGION, () -> answered.get() == 0);
            queued.get().call();
            assertTrue(prepared.isDone() && !prepared.isCompletedExceptionally());
        }
        assertEquals(1, answered.get());
    }

    @Test
    public void aClosingEngineHasNothingToPrepare() throws Exception {
        assertTrue(engine(() -> {
        }).prepareStructures(REGION, () -> true).isDone());
    }

    @Test
    public void whatWaitsForAWorkerIsDroppedWhenTheEngineCloses() throws Exception {
        tasks.openBackgroundTaskAdmission();
        IrisEngine engine = engine(() -> {
        });
        try (MockedStatic<J> scheduler = scheduler()) {
            CompletableFuture<Void> prepared = engine.prepareStructures(REGION, () -> true);
            closing.set(true);
            engine.awaitStructureLookAhead();
            assertTrue(prepared.isDone() && !prepared.isCompletedExceptionally());
            assertTrue(engine.prepareStructures(REGION, () -> true).isDone());
        }
        assertEquals(0, answered.get());
        assertEquals(0, sessions.activeLeases());
    }

    @Test
    public void aReplacementRuntimeStopsQueuedPlanningEvenWhenSessionsRemainOpen() throws Exception {
        tasks.openBackgroundTaskAdmission();
        IrisEngine engine = engine(() -> {});
        try (MockedStatic<J> scheduler = scheduler()) {
            CompletableFuture<Void> planned = engine.prepareStructures(REGION, () -> true);
            engine.runtime = mock(EngineRuntime.class);
            queued.get().call();
            assertTrue(planned.isDone() && !planned.isCompletedExceptionally());
        }
        assertEquals(0, answered.get());
        assertEquals(0, sessions.activeLeases());
    }

    private IrisEngine engine(Runnable whenPlanned) throws Exception {
        IrisEngine engine = mock(IrisEngine.class);
        EngineThreadState threads = new EngineThreadState();
        IrisStructureComponent structures = mock(IrisStructureComponent.class);
        doAnswer(call -> {
            Consumer<Runnable> unknown = call.getArgument(1);
            for (int answer = 0; answer < 2; answer++) {
                unknown.accept(() -> {
                    assertSame(engine, IrisContext.require().getEngine());
                    answered.incrementAndGet();
                });
            }
            assertSame(binding, threads.binding());
            whenPlanned.run();
            return null;
        }).when(structures).plan(eq(REGION), any());
        EngineMantle mantle = mock(EngineMantle.class);
        when(mantle.getRegisteredComponents()).thenReturn(Map.<MantleFlag, MantleComponent>of(ReservedFlag.JIGSAW, structures));
        when(engine.getMantle()).thenReturn(mantle);
        GenerationRuntime generation = mock(GenerationRuntime.class);
        binding = new IrisEngine.GenerationRuntimeBinding(engine, generation);
        engine.runtime = mock(EngineRuntime.class);
        when(engine.runtime.generation()).thenReturn(generation);
        when(engine.getActiveGenerationRuntimeBinding()).thenReturn(binding);
        when(engine.acquireGenerationLease(any())).thenAnswer(call -> sessions.acquire(call.getArgument(0)));
        set(engine, "backgroundTasks", tasks);
        set(engine, "threadState", threads);
        set(engine, "generationSessions", sessions);
        set(engine, "nativeStructureVolumeQueriesEnabled", new AtomicBoolean());
        set(engine, "structureLookAheads", new HashSet<>());
        set(engine, "closing", closing);
        doCallRealMethod().when(engine).prepareStructures(any(), any());
        doCallRealMethod().when(engine).awaitStructureLookAhead();
        return engine;
    }

    private static void set(IrisEngine engine, String name, Object value) throws ReflectiveOperationException {
        Field field = IrisEngine.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(engine, value);
    }

    @SuppressWarnings("unchecked")
    private MockedStatic<J> scheduler() {
        MockedStatic<J> scheduler = mockStatic(J.class);
        scheduler.when(() -> J.a(any(Callable.class))).thenAnswer(call -> {
            queued.set(call.getArgument(0));
            return new FutureTask<>(() -> null);
        });
        return scheduler;
    }
}
