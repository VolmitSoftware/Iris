/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.generation.chunk.TerrainChunk;
import art.arcane.iris.generation.chunk.ChunkDataHunkView;
import art.arcane.iris.generation.chunk.TerrainChunkBiomeHunkView;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.history.RegenerationPass;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainReceiptStorage;
import art.arcane.iris.configuration.IrisSettings;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator.ChunkData;

import java.util.concurrent.TimeUnit;

public final class InPlaceChunkRegenerator implements RegenerationPass.Platform<TerrainChunk> {
    private static final int BIOME_STEP = 4;
    private final World world;
    private final IrisEngine engine;
    private final VolmitSender sender;
    private final Player player;
    private final int centerChunkX;
    private final int centerChunkZ;
    private final int radius;
    private long lastUpdate;
    private BossBar progressBar;

    public InPlaceChunkRegenerator(World world, Engine engine, VolmitSender sender, int centerChunkX, int centerChunkZ, int radius) {
        this.world = world;
        this.engine = (IrisEngine) engine;
        this.sender = sender;
        this.player = sender.player();
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        this.radius = radius;
    }

    public void start() {
        if (RegenerationService.start(engine.getWorld().identity(), centerChunkX, centerChunkZ, radius,
                () -> new RegenerationPass<>(engine, this), this::report)) {
            sender.sendMessage(IrisLanguage.text(RuntimeProgressMessages.REGEN_WARNING));
        } else {
            sender.sendMessage(RegenerationProgress.busy(world.getName()));
        }
    }

    private void report(RegenerationService.Progress progress) {
        if (progress.failure() != null) IrisLogging.reportError(progress.failure());
        boolean running = progress.state() == RegenerationService.State.RUNNING;
        long now = System.nanoTime();
        if (running && progress.processed() > 0 && now - lastUpdate < TimeUnit.MILLISECONDS.toNanos(250)) return;
        lastUpdate = now;
        J.runEntity(player, () -> {
            String status = RegenerationProgress.describe(progress);
            if (running) {
                sender.sendAction(status);
                if (IrisSettings.get().getGeneral().isProgressBossBar()) {
                    if (progressBar == null) {
                        progressBar = Bukkit.createBossBar(status, BarColor.BLUE, BarStyle.SEGMENTED_20);
                        progressBar.addPlayer(player);
                    }
                    progressBar.setTitle(status);
                    progressBar.setProgress((double) progress.processed() / progress.total());
                }
            } else {
                if (progressBar != null) {
                    progressBar.removeAll();
                    progressBar = null;
                }
                sender.sendMessage(status);
            }
        });
    }

    @Override
    public boolean exists(int x, int z) throws Exception {
        var probe = BukkitPlatform.isPaperServer()
                ? BukkitPlatform.chunkAtAsync(world, x, z, false)
                : J.sfut(() -> BukkitPlatform.chunkAtAsync(world, x, z, false)).thenCompose(result -> result);
        return probe.get(60, TimeUnit.SECONDS) != null;
    }

    @Override
    public RegenerationPass.Buffer<TerrainChunk> buffer(int x, int z) throws Exception {
        TerrainChunk buffer = RegenerationService.onOwner(task -> schedule(x, z, task), () -> TerrainChunk.create(world));
        return new RegenerationPass.Buffer<>(buffer, new ChunkDataHunkView(buffer.getChunkData()),
                new TerrainChunkBiomeHunkView(buffer));
    }

    @Override
    public void schedule(int x, int z, Runnable task) {
        if (!J.runRegion(world, x, z, task)) throw new IllegalStateException("Region rejected regeneration at " + x + "," + z);
    }

    @Override
    public boolean apply(int chunkX, int chunkZ, TerrainChunk buffer, RegenerationPass.Receipt receipt, Runnable install,
                         IrisEngine.GenerationRuntimeBinding scratch) {
        if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
        Chunk chunk = world.getChunkAt(chunkX, chunkZ, false);
        if (chunk == null) return false;
        ChunkSnapshot previous = chunk.getChunkSnapshot(false, true, false);
        Entity[] entities = chunk.getEntities();
        var tiles = chunk.getTileEntities();
        try {
            applyTerrain(chunk, chunkX, chunkZ, buffer, previous);
            install.run();
            EngineBukkitOps.updateChunk(engine, chunk, engine.getMantle().getMantle());
            if (receipt != null) {
                var data = chunk.getPersistentDataContainer();
                data.set(NamespacedKey.fromString(NativeTerrainReceiptStorage.STRUCTURE_ACTIVATION_KEY),
                        PersistentDataType.LONG, receipt.activation());
                data.set(NamespacedKey.fromString(NativeTerrainReceiptStorage.NBT_KEY),
                        PersistentDataType.BYTE_ARRAY, receipt.bytes());
            }
        } catch (Throwable failure) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = world.getMinHeight(); y < world.getMaxHeight(); y++) {
                        chunk.getBlock(x, y, z).setBlockData(previous.getBlockData(x, y, z), false);
                        if ((x | y | z) % 4 == 0) world.setBiome((chunkX << 4) + x, y, (chunkZ << 4) + z, previous.getBiome(x, y, z));
                    }
                }
            }
            for (var tile : tiles) tile.update(true, false);
            throw failure;
        }
        for (Entity entity : entities) {
            if (!(entity instanceof Player)) entity.remove();
        }
        world.refreshChunk(chunkX, chunkZ);
        return true;
    }

    private void applyTerrain(Chunk chunk, int chunkX, int chunkZ, TerrainChunk buffer, ChunkSnapshot previous) {
        int minHeight = world.getMinHeight();
        int maxHeight = world.getMaxHeight();
        if (!INMS.get().applyChunkBlocks(chunk, buffer)) {
            applyBlockDiffs(chunk, previous, buffer.getChunkData(), minHeight, maxHeight);
        }

        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int x = 0; x < 16; x += BIOME_STEP) {
            for (int z = 0; z < 16; z += BIOME_STEP) {
                for (int y = minHeight; y < maxHeight; y += BIOME_STEP) {
                    NativeBiome biome = buffer.getBiome(x, y, z);
                    if (biome != null) {
                        Biome bukkitBiome = (Biome) biome.nativeHandle();
                        if (world.getBiome(baseX + x, y, baseZ + z) != bukkitBiome) {
                            world.setBiome(baseX + x, y, baseZ + z, bukkitBiome);
                        }
                    }
                }
            }
        }

    }

    public static void applyBlockDiffs(
            Chunk chunk,
            ChunkData generated,
            int minHeight,
            int maxHeight
    ) {
        applyBlockDiffs(
                chunk,
                chunk.getChunkSnapshot(false, false, false),
                generated,
                minHeight,
                maxHeight);
    }

    public static void applyBlockDiffs(
            Chunk chunk,
            ChunkSnapshot snapshot,
            ChunkData generated,
            int minHeight,
            int maxHeight
    ) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = minHeight; y < maxHeight; y++) {
                    Material target = generated.getType(x, y, z);
                    if (snapshot.getBlockType(x, y, z) != target) {
                        chunk.getBlock(x, y, z).setBlockData(generated.getBlockData(x, y, z), false);
                        continue;
                    }

                    if (target == Material.AIR) {
                        continue;
                    }

                    BlockData data = generated.getBlockData(x, y, z);
                    if (!data.equals(snapshot.getBlockData(x, y, z))) {
                        chunk.getBlock(x, y, z).setBlockData(data, false);
                    }
                }
            }
        }
    }
}
