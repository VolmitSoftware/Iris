package art.arcane.iris.modded.command;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.world.pregen.PregenConcurrencyController;
import art.arcane.iris.world.pregen.PregenListener;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime.ChunkLoad;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedPregenMethodMemoryTest {
    @Test
    public void requestsPastTheControllerLimitWaitUntilAChunkCompletes() throws Exception {
        IrisSettings configured = new IrisSettings();
        configured.getPregen().setModdedPregenInFlight(512);
        NativePregenRuntime runtime = mock(NativePregenRuntime.class);
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        PregenListener listener = mock(PregenListener.class);
        CompletableFuture<ChunkLoad> first = new CompletableFuture<>();
        CompletableFuture<ChunkLoad> second = new CompletableFuture<>();
        when(runtime.worldIdentity()).thenReturn("example:terrain");
        when(runtime.isRunning()).thenReturn(true);
        when(runtime.loadChunk(0, 0)).thenReturn(first);
        when(runtime.loadChunk(1, 0)).thenReturn(second);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (MockedStatic<IrisSettings> settings = mockStatic(IrisSettings.class)) {
            settings.when(IrisSettings::get).thenReturn(configured);
            ModdedPregenMethod method = new ModdedPregenMethod(new ModdedPregenMethod.Configuration(runtime, engine, false));
            PregenConcurrencyController controller = new PregenConcurrencyController(512, 1, 1024, 1, 1D, System::currentTimeMillis,
                    () -> invokeWake(method));
            Field field = ModdedPregenMethod.class.getDeclaredField("concurrency");
            field.setAccessible(true);
            field.set(method, controller);

            assertEquals(1, controller.limit());

            method.generateChunk(0, 0, listener);
            CountDownLatch started = new CountDownLatch(1);
            Future<?> pending = executor.submit(() -> {
                started.countDown();
                method.generateChunk(1, 0, listener);
            });
            assertTrue(started.await(5L, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> pending.get(100L, TimeUnit.MILLISECONDS));
            verify(runtime, never()).loadChunk(1, 0);

            first.complete(new ChunkLoad(true, null));
            pending.get(5L, TimeUnit.SECONDS);
            verify(runtime).loadChunk(1, 0);
            second.complete(new ChunkLoad(true, null));
            verify(listener).onChunkGenerated(0, 0);
            verify(listener).onChunkGenerated(1, 0);
        } finally {
            first.complete(new ChunkLoad(true, null));
            second.complete(new ChunkLoad(true, null));
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5L, TimeUnit.SECONDS));
        }
    }

    @Test
    public void theMantleAroundAChunkIsCleanedOffTheThreadThatCompletesIt() throws Exception {
        NativePregenRuntime runtime = mock(NativePregenRuntime.class);
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        CompletableFuture<ChunkLoad> chunk = new CompletableFuture<>();
        CompletableFuture<Thread> cleaned = new CompletableFuture<>();
        when(runtime.worldIdentity()).thenReturn("example:terrain");
        when(runtime.isRunning()).thenReturn(true);
        when(runtime.loadChunk(0, 0)).thenReturn(chunk);
        doAnswer(invocation -> cleaned.complete(Thread.currentThread()))
                .when(engine.getMantle()).cleanupChunksCoveredBy(eq(0), eq(0), eq(true), any());
        try (MockedStatic<IrisSettings> settings = mockStatic(IrisSettings.class)) {
            settings.when(IrisSettings::get).thenReturn(new IrisSettings());
            ModdedPregenMethod method = new ModdedPregenMethod(new ModdedPregenMethod.Configuration(runtime, engine, false));
            method.generateChunk(0, 0, mock(PregenListener.class));
            chunk.complete(new ChunkLoad(true, null));

            assertNotSame(Thread.currentThread(), cleaned.get(5L, TimeUnit.SECONDS));
        }
    }

    private static void invokeWake(ModdedPregenMethod method) {
        try {
            Method wake = ModdedPregenMethod.class.getDeclaredMethod("wakeAdmission");
            wake.setAccessible(true);
            wake.invoke(method);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
