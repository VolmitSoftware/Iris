package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.world.GenerationStall;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import art.arcane.volmlib.util.math.Position2;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class AsyncPregenFinishTest {
    private static final int CHUNKS = 9;
    private static final int PLACES = 64;
    private static final long ARRIVAL = TimeUnit.MINUTES.toNanos(4L * GenerationStall.LIMIT_MINUTES);

    private final AsyncPregenMethod method = mock(AsyncPregenMethod.class, CALLS_REAL_METHODS);
    private final PregenListener listener = mock(PregenListener.class);
    private final PregenAdmissionGate admission = new PregenAdmissionGate(PLACES, 1L, System::currentTimeMillis);
    private final PregenInFlightRequests inFlightRequests = new PregenInFlightRequests();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicLong elapsed = new AtomicLong();
    private final AtomicBoolean closing = new AtomicBoolean();
    private final Engine engine = mock(Engine.class);
    private volatile long step = TimeUnit.SECONDS.toNanos(30L);
    private volatile Runnable onClock = () -> {
    };
    private IrisSettings previousSettings;
    private MockedStatic<INMS> nms;

    @Before
    public void build() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        INMSBinding binding = mock(INMSBinding.class);
        when(binding.requestChunk(any(), anyInt(), anyInt())).thenAnswer(call -> {
            Request request = new Request();
            requests.add(request);
            return request;
        });
        nms = mockStatic(INMS.class);
        nms.when(INMS::get).thenReturn(binding);
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        PregenSerialWorker mantleCleanup = mock(PregenSerialWorker.class);
        when(mantleCleanup.submit(any())).thenReturn(true);
        set("world", world);
        set("admission", admission);
        set("inFlightRequests", inFlightRequests);
        set("mantleCleanup", mantleCleanup);
        set("generationFailure", new AtomicReference<>());
        set("regionPending", new ConcurrentHashMap<>());
        set("regionChunks", new ConcurrentHashMap<>());
        set("lastFailedReleaseLogAt", new AtomicLong());
        set("slowRequestWarnIntervalMs", 15_000);
        set("inFlight", new AtomicInteger());
        set("submitted", new AtomicLong());
        set("completed", completed);
        set("failed", failed);
        set("lastProgressAt", new AtomicLong());
        set("concurrency", new PregenConcurrencyController(PLACES, PLACES, 1, 1, 1D, System::currentTimeMillis, () -> {
        }));
        set("closing", closing);
        set("hydrology", new PregenHydrology(() -> null));
        set("slowRequestExecutor", (Executor) check -> {
        });
        Constructor<?> executor = Class.forName(AsyncPregenMethod.class.getName() + "$TicketExecutor").getDeclaredConstructor(AsyncPregenMethod.class);
        executor.setAccessible(true);
        set("executor", executor.newInstance(method));
        doAnswer(call -> new GenerationStall(() -> completed.get() + failed.get(), () -> engine, this::readClock)).when(method).stall();
    }

    @After
    public void restore() {
        nms.close();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void aNormalEndWaitsForASlowFirstChunkAndFinishesAll() throws Exception {
        step = 0L;
        AtomicInteger openWhenClosing = new AtomicInteger(-1);
        doNothing().when(method).init();
        doNothing().when(method).save();
        doNothing().when(method).onRegionBounds(anyInt(), anyInt(), anyInt(), anyInt());
        doAnswer(call -> {
            openWhenClosing.set(inFlightRequests.size());
            return null;
        }).when(method).close();
        PregenTask task = PregenTask.builder().center(new Position2(0, 0)).radiusX(16).radiusZ(16).build();
        Thread server = Thread.ofPlatform().start(() -> {
            while (requests.size() < CHUNKS) {
                Thread.onSpinWait();
            }
            sleep(300L);
            requests.forEach(Request::arrive);
        });

        new IrisPregenerator(task, method, listener, null).start();
        server.join();

        assertEquals("no chunk is left for the short wait of a close", 0, openWhenClosing.get());
        assertEquals(CHUNKS, completed.get());
        assertEquals(0L, failed.get());
    }

    @Test
    public void aSlowFirstChunkIsNotAbandonedWhileItsWorldStillPlansLand() {
        submit(CHUNKS);
        planLand();
        onClock = () -> {
            if (elapsed.get() >= ARRIVAL) {
                requests.forEach(Request::arrive);
            }
        };

        method.finish(() -> false);

        assertTrue(elapsed.get() >= ARRIVAL);
        assertEquals(CHUNKS, completed.get());
        assertEquals(0L, failed.get());
    }

    @Test
    public void aHangEndsAndLetsGoOfEveryChunk() {
        submit(CHUNKS);
        requests.getFirst().arrive();

        method.finish(() -> false);

        assertEquals(1L, completed.get());
        assertEquals(CHUNKS - 1L, failed.get());
        assertEquals(PLACES, admission.availablePermits());
        requests.forEach(request -> assertEquals(1, request.closed.get()));
        assertTrue(elapsed.get() >= TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));
    }

    @Test
    public void aStopEndsTheWaitAtOnceAndLeavesTheChunksToTheClose() {
        submit(CHUNKS);

        method.finish(() -> true);

        assertEquals(CHUNKS, inFlightRequests.size());
        assertEquals(0L, failed.get());
        requests.forEach(request -> assertEquals(0, request.closed.get()));
    }

    @Test
    public void lostChunksGiveTheirPlacesBackInTheMiddleOfARun() {
        submit(PLACES);
        cancelIfStuck();

        method.generateChunk(0, 1, listener);

        assertEquals(PLACES + 1, requests.size());
        assertEquals(PLACES, failed.get());
        requests.subList(0, PLACES).forEach(request -> assertEquals(1, request.closed.get()));
        assertEquals(0, requests.getLast().closed.get());
        assertEquals(PLACES - 1, admission.availablePermits());
        assertTrue(elapsed.get() >= TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));
    }

    @Test
    public void aFullRunKeepsWaitingWhileItsWorldStillPlansLand() {
        submit(PLACES);
        cancelIfStuck();
        planLand();
        onClock = () -> {
            if (elapsed.get() >= ARRIVAL) {
                requests.getFirst().arrive();
            }
        };

        method.generateChunk(0, 1, listener);

        assertEquals(PLACES + 1, requests.size());
        assertEquals(1L, completed.get());
        assertEquals(0L, failed.get());
    }

    @Test
    public void aGenerationFailureLetsGoOfEveryChunk() {
        submit(CHUNKS);

        method.onChunkGenerationFailed(0, 0, new IllegalStateException("broken pack"));

        requests.forEach(request -> assertEquals(1, request.closed.get()));
        assertFalse(requests.isEmpty());
    }

    private void submit(int chunks) {
        for (int x = 0; x < chunks; x++) {
            method.generateChunk(x, 0, listener);
        }
        assertEquals(chunks, requests.size());
        elapsed.set(0L);
    }

    private void planLand() {
        IrisComplex complex = mock(IrisComplex.class);
        HydrologyRuntime hydrology = mock(HydrologyRuntime.class);
        when(engine.getComplex()).thenReturn(complex);
        when(complex.getHydrologyRuntime()).thenReturn(hydrology);
        when(hydrology.previewRevision()).thenAnswer(call -> elapsed.get() / TimeUnit.MINUTES.toNanos(2L));
    }

    private long readClock() {
        long now = elapsed.addAndGet(step);
        onClock.run();
        return now;
    }

    /** Turns a wait that never ends into a failed test. */
    private void cancelIfStuck() {
        CompletableFuture.delayedExecutor(10L, TimeUnit.SECONDS).execute(() -> closing.set(true));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void set(String name, Object value) throws Exception {
        Field field = AsyncPregenMethod.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(method, value);
    }

    private static final class Request implements NativeChunkRequest {
        private final CompletableFuture<Chunk> chunk = new CompletableFuture<>();
        private final AtomicInteger closed = new AtomicInteger();

        private void arrive() {
            chunk.complete(mock(Chunk.class));
        }

        @Override
        public CompletableFuture<Chunk> chunk() {
            return chunk;
        }

        @Override
        public void close() {
            closed.incrementAndGet();
        }
    }
}
