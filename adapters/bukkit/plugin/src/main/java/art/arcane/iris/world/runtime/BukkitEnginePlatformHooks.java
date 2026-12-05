/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.world.runtime;

import art.arcane.iris.api.world.IrisWorldPhase;
import art.arcane.iris.generation.mantle.CustomBlockOwnership;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.spi.FailurePropagation;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.iris.world.event.IrisEngineHotloadEvent;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.IrisCodeWorkspace;
import art.arcane.iris.platform.bukkit.api.IrisApiEventService;
import art.arcane.iris.world.WorldMaintenance;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.world.history.SavedTerrainChunk;

import java.util.concurrent.CompletableFuture;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionRuntimeContract;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.collection.KList;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import java.util.function.Supplier;

public final class BukkitEnginePlatformHooks implements EnginePlatformHooks {
    private final RegionScheduler scheduler;
    private final ExternalDataService externalData;
    private final DatapackIngestService datapackIngest;
    private final IrisDatapackInstaller datapackInstaller;
    private final GeneratedWorlds worlds;
    private final Supplier<INMSBinding> nativeBinding;

    public BukkitEnginePlatformHooks(
            RegionScheduler scheduler,
            ExternalDataService externalData,
            DatapackIngestService datapackIngest,
            IrisDatapackInstaller datapackInstaller,
            GeneratedWorlds worlds,
            Supplier<INMSBinding> nativeBinding
    ) {
        this.worlds = worlds;
        this.nativeBinding = nativeBinding;
        this.scheduler = scheduler;
        this.externalData = externalData;
        this.datapackIngest = datapackIngest;
        this.datapackInstaller = datapackInstaller;
    }

    @Override
    public boolean removeCustomBlock(Engine engine, NativeBlockPoint position, CustomBlockOwnership.Entry entry) {
        return externalData != null && externalData.removeGenerated(
                BukkitWorldBinding.world(engine.getWorld()).getBlockAt(position.x(), position.y(), position.z()), entry);
    }

    @Override
    public CompletableFuture<Void> flushSavedTerrainCapture(Engine engine) {
        return nativeBinding.get().flushSavedTerrainCapture(BukkitWorldBinding.world(engine.getWorld()));
    }

    @Override
    public CompletableFuture<SavedTerrainChunk> captureSavedTerrainChunk(Engine engine, int chunkX, int chunkZ) {
        return BukkitSavedTerrainCapture.capture(engine, chunkX, chunkZ);
    }

    @Override
    public KList<NativeStructureVolume> nativeStructureVolumes(Engine engine, int minX, int minZ, int maxX, int maxZ) {
        return nativeBinding.get().nativeStructureVolumes(engine, minX, minZ, maxX, maxZ);
    }

    @Override
    public void refreshWorkspace(Engine engine) {
        new IrisCodeWorkspace(new IrisProject(engine.getPackSource().toFile())).updateWorkspace();
    }

    @Override
    public void refreshDatapackWorkspace(Engine engine) {
        IrisData data = IrisData.openRuntime(engine.getPackSource().toFile());
        try {
            datapackIngest.refreshWorkspace(data);
        } finally {
            data.close();
        }
    }

    @Override
    public void reloadDatapacks(Engine engine) {
        datapackInstaller.installDataPacks(false);
    }

    @Override
    public void fireHotloadEvent(Engine engine) {
        engine.getEnvironment().platform().get().callEvent(new IrisEngineHotloadEvent(engine));
        IrisApiEventService.fireWorldPhase(BukkitWorldBinding.world(engine.getWorld()), IrisWorldPhase.ENGINE_HOTLOADED);
    }

    @Override
    public void validateDimensionHotload(Engine engine, IrisDimension replacement) {
        IrisDimensionRuntimeContract.requireHotloadCompatible(
                "Bukkit Studio world '" + engine.getWorld().name() + "'",
                engine.getDimension(),
                replacement,
                "iris");
    }

    @Override
    public void prepareRuntimeHotload(Engine engine) {
        nativeBinding.get().invalidateNativeStructureVolumeIndex(engine);
    }

    @Override
    public void applyWorldBoundary(Engine engine) {
        IrisDimension expectedDimension = engine.getDimension();
        IrisWorldBoundary configuredBoundary = expectedDimension.getWorldBoundary();
        if (configuredBoundary == null) {
            return;
        }
        IrisWorld expectedIrisWorld = engine.getWorld();
        World expectedWorld = BukkitWorldBinding.world(expectedIrisWorld);
        if (expectedWorld == null) {
            return;
        }
        IrisWorldBoundary boundary;
        try {
            boundary = IrisWorldBoundary.snapshot(configuredBoundary);
        } catch (Throwable error) {
            IrisLogging.error("Invalid Iris world boundary for " + expectedWorld.getName() + ".");
            IrisLogging.reportError(error);
            throw propagateBoundaryFailure("Invalid Iris world boundary for '" + expectedWorld.getName() + "'.", error);
        }
        if (!scheduler.runGlobal(() -> applyWorldBoundary(engine, expectedDimension, expectedIrisWorld, expectedWorld, boundary))) {
            IllegalStateException failure = new IllegalStateException(
                    "Bukkit global scheduler rejected world-boundary application for '" + expectedWorld.getName() + "'.");
            IrisLogging.error(failure.getMessage());
            IrisLogging.reportError(failure);
            throw failure;
        }
    }

    @Override
    public boolean isMainThread() {
        return Bukkit.isPrimaryThread();
    }

    @Override
    public boolean isPregeneratorActive(Engine engine) {
        IrisWorld world = engine.getWorld();
        if (world == null) {
            return false;
        }
        PregeneratorJob pregeneratorJob = PregeneratorJob.getInstance();
        return pregeneratorJob != null && pregeneratorJob.targetsWorldIdentity(world.identity());
    }

    @Override
    public void shutdownPregenerator(Engine engine) {
        IrisWorld world = engine.getWorld();
        if (world != null) {
            PregeneratorJob.shutdownInstanceForWorld(world.identity());
        }
    }

    @Override
    public boolean shouldDisableChunkContextCache(Engine engine) {
        IrisWorld world = engine.getWorld();
        if (!scheduler.isFolia() || world == null || !world.hasPlatformWorld()) {
            return false;
        }
        boolean maintenanceActive = WorldMaintenance.isWorldMaintenanceActive(world.identity());
        return EngineMode.shouldDisableContextCacheForMaintenance(maintenanceActive, isPregeneratorActive(engine));
    }

    @Override
    public boolean shouldSkipMantleCleanup(Engine engine) {
        IrisWorld world = engine.getWorld();
        return world != null
                && WorldMaintenance.isWorldMaintenanceActive(world.identity())
                && !isPregeneratorActive(engine);
    }

    @Override
    public boolean shouldSkipMantleMarkerRead(Engine engine, int chunkX, int chunkZ) {
        IrisWorld irisWorld = engine.getWorld();
        if (!scheduler.isFolia() || irisWorld == null || !irisWorld.hasPlatformWorld()) {
            return false;
        }
        World world = BukkitWorldBinding.world(irisWorld);
        return world != null && scheduler.isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    @Override
    public boolean shouldRefuseGeneration(Engine engine) {
        if (!scheduler.isFolia() || !engine.getWorld().hasPlatformWorld()) {
            return false;
        }
        World world = BukkitWorldBinding.world(engine.getWorld());
        return world != null && worlds.isMaintenanceBypassingMantleStages(world);
    }

    static void applyWorldBoundary(WorldBorder worldBorder, IrisWorldBoundary boundary) {
        if (boundary == null) {
            return;
        }
        worldBorder.setCenter(boundary.getCenter().getX(), boundary.getCenter().getZ());
        worldBorder.setSize(boundary.getSize());
        worldBorder.setWarningDistance(boundary.getWarningDistance());
        worldBorder.setDamageBuffer(boundary.getDamageBuffer());
        worldBorder.setDamageAmount(boundary.getDamageAmount());
    }

    private static void applyWorldBoundary(Engine engine, IrisDimension expectedDimension,
                                           IrisWorld expectedIrisWorld, World expectedWorld,
                                           IrisWorldBoundary boundary) {
        if (engine.isClosed() || engine.isClosing() || engine.getDimension() != expectedDimension
                || engine.getWorld() != expectedIrisWorld
                || BukkitWorldBinding.world(expectedIrisWorld) != expectedWorld) {
            return;
        }
        try {
            applyWorldBoundary(expectedWorld.getWorldBorder(), boundary);
        } catch (Throwable error) {
            IrisLogging.error("Failed to apply Iris world boundary to " + expectedWorld.getName() + ".");
            IrisLogging.reportError(error);
            throw propagateBoundaryFailure("Failed to apply Iris world boundary to '"
                    + expectedWorld.getName() + "'.", error);
        }
    }

    private static RuntimeException propagateBoundaryFailure(String message, Throwable error) {
        return FailurePropagation.unchecked(error, checked -> new IllegalStateException(message, checked));
    }
}
