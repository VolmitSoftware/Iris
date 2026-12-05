package art.arcane.iris;

import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.spi.CleanupFailures;
import java.util.function.Supplier;
import art.arcane.iris.generation.runtime.IrisWorldManager;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.World;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Stops the Iris world generators: quiesces them while the server stops and the server still owns its chunk
 * work, or blocks generation and closes them, and keeps the block loot they still hold.
 */
final class GeneratorShutdown {
    private static final long SERVER_STOP_PREGEN_TIMEOUT_MILLIS = 30000L;

    private final RegionScheduler scheduler;
    private final RuntimeSession session;
    private final GeneratedWorlds worlds;
    private final Supplier<INMSBinding> nativeBinding;

    GeneratorShutdown(RegionScheduler scheduler, RuntimeSession session, GeneratedWorlds worlds,
                      Supplier<INMSBinding> nativeBinding) {
        this.scheduler = scheduler;
        this.session = session;
        this.worlds = worlds;
        this.nativeBinding = nativeBinding;
    }

    void quiesceForServerStop(String reason) {
        CleanupFailures.report("Failed to quiesce the Iris pregenerator before server shutdown.", this::quiescePregenerator);

        for (World world : Bukkit.getWorlds()) {
            PlatformChunkGenerator generator = worlds.access(world);
            if (generator == null) {
                continue;
            }
            worlds.beginMaintenance(world, reason, false);
            session.deferToServerStop(generator);
            generator.quiesceForServerShutdown();
        }
    }

    private void quiescePregenerator() {
        if (scheduler.isFolia()) {
            PregeneratorJob.shutdownAndWait(SERVER_STOP_PREGEN_TIMEOUT_MILLIS);
            return;
        }
        List<World> loadedWorlds = Bukkit.getWorlds();
        PregeneratorJob.shutdownAndWait(SERVER_STOP_PREGEN_TIMEOUT_MILLIS, () -> {
            for (World world : loadedWorlds) {
                nativeBinding.get().pollChunkTask(world);
            }
        });
    }

    void preservePendingBlockDrops() {
        for (World world : Bukkit.getWorlds()) {
            PlatformChunkGenerator generator = worlds.access(world);
            if (generator != null && generator.getEngine() != null
                    && generator.getEngine().getWorldManager() instanceof IrisWorldManager manager) {
                manager.flushPendingBlockDropsAsync().whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        IrisLogging.reportError("Failed to preserve pending block loot before Iris teardown.", failure);
                    }
                });
            }
        }
    }

    void drain(String reason, long timeoutSeconds) {
        RuntimeLifecycle lifecycle = session.lifecycle();
        List<World> irisWorlds = new ArrayList<>();
        List<PlatformChunkGenerator> generators = new ArrayList<>();
        if (lifecycle.serverStopDeferred()) {
            generators.addAll(session.deferredShutdownGenerators());
        } else {
            for (World world : Bukkit.getWorlds()) {
                PlatformChunkGenerator generator = worlds.access(world);
                if (generator != null) {
                    irisWorlds.add(world);
                    generators.add(generator);
                }
            }
        }
        if (generators.isEmpty()) {
            lifecycle.recordGeneratorDrain(true);
            Iris.debug("No Iris worlds to freeze.");
            return;
        }

        for (World world : irisWorlds) {
            worlds.beginMaintenance(world, reason, true);
        }

        Scheduler.attempt(PregeneratorJob::shutdownInstance);

        List<CompletableFuture<Void>> closes = new ArrayList<>();
        for (PlatformChunkGenerator generator : generators) {
            CleanupFailures.report(() -> closes.add(generator.closeAsync()));
        }

        if (closes.isEmpty()) {
            return;
        }

        try {
            CompletableFuture.allOf(closes.toArray(new CompletableFuture<?>[0]))
                    .get(timeoutSeconds, TimeUnit.SECONDS);
            boolean everyGeneratorClosed = closes.size() == generators.size();
            lifecycle.recordGeneratorDrain(everyGeneratorClosed);
            if (everyGeneratorClosed) {
                Iris.debug("All Iris chunk generators parked. Safe to unload.");
            }
        } catch (TimeoutException e) {
            IrisLogging.reportError("Iris generator drain timed out after " + timeoutSeconds + "s.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            IrisLogging.reportError("Iris generator drain was interrupted.", e);
        } catch (ExecutionException e) {
            IrisLogging.reportError(e.getCause() == null ? e : e.getCause());
        }
    }

    void removeWorldGenerationHooks() {
        CleanupFailures.report("Failed to remove Iris world-generation hooks.", () -> {
            if (INMS.isBound()) {
                nativeBinding.get().uninjectBukkit();
            }
        });
    }
}
