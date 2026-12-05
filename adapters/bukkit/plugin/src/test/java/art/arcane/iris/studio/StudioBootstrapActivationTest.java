package art.arcane.iris.studio;

import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.bukkit.BukkitWorld;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.World;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StudioBootstrapActivationTest {
    @Test(timeout = 5000L)
    public void activationReturnsPendingFutureAndFinishesOnlyAfterNativeRings() throws Exception {
        verifyActivation(false);
    }

    @Test(timeout = 5000L)
    public void failedNativeRingsPreserveCauseAndDoNotEndBootstrap() throws Exception {
        verifyActivation(true);
    }

    // Mockito's class matcher yields the raw Supplier type.
    @SuppressWarnings("unchecked")
    private void verifyActivation(boolean fail) throws Exception {
        BukkitWorldGenerator provider = mock(BukkitWorldGenerator.class);
        World world = mock(World.class);
        INMSBinding nms = mock(INMSBinding.class);
        CompletableFuture<Void> rings = new CompletableFuture<>();
        when(nms.completeStudioStructureBootstrap(world)).thenReturn(rings);
        try (MockedStatic<Scheduler> scheduling = mockStatic(Scheduler.class)) {
            scheduling.when(() -> Scheduler.supplyOnServerThread(any(Supplier.class))).thenAnswer(invocation -> {
                Supplier<?> supplier = invocation.getArgument(0);
                return CompletableFuture.completedFuture(supplier.get());
            });
            scheduling.when(() -> Scheduler.completeOnServerThread(any(Runnable.class))).thenAnswer(invocation -> {
                Runnable runnable = invocation.getArgument(0);
                runnable.run();
                return CompletableFuture.completedFuture(null);
            });

            CompletableFuture<Void> activation = activate(world, provider, nms);
            assertFalse(activation.isDone());
            verify(provider, never()).endStudioEntryBootstrap();

            if (fail) {
                IllegalStateException failure = new IllegalStateException("ring calculation failed");
                rings.completeExceptionally(failure);
                CompletionException reported = assertThrows(CompletionException.class, activation::join);
                assertSame(failure, reported.getCause());
                verify(provider, never()).endStudioEntryBootstrap();
            } else {
                rings.complete(null);
                activation.join();
                verify(provider).endStudioEntryBootstrap();
            }
        }
    }

    private CompletableFuture<Void> activate(World world, PlatformChunkGenerator provider, INMSBinding nms) {
        return new BukkitStudioWorlds(() -> nms, new GeneratedWorlds(() -> null), mock(WorldEvacuation.class),
                mock(MultiverseCoreLink.class), mock(WorldRuntimeControlAccess.class)).finishEntryBootstrap(new BukkitWorld(world), provider);
    }
}
