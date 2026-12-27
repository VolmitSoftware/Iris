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
import art.arcane.iris.platform.bukkit.chunk.TicketHolder;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.generation.chunk.TerrainChunk;
import art.arcane.iris.generation.chunk.ChunkDataHunkView;
import art.arcane.iris.generation.chunk.TerrainChunkBiomeHunkView;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.history.RegenerationPass;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeSavedChunkRequest;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainAccess;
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
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator.ChunkData;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class InPlaceChunkRegenerator implements RegenerationPass.Platform<InPlaceChunkRegenerator.Replacement, NativeTerrainAccess.ReplacedGround> {
    private final World world;
    private final TicketHolder tickets;
    private final IrisEngine engine;
    private final VolmitSender sender;
    private final Player player;
    private final int centerChunkX;
    private final int centerChunkZ;
    private final int radius;
    private long lastUpdate;
    private BossBar progressBar;

    static final class Replacement {
        private final TerrainChunk terrain;
        /** What the old chunk refers to, or null in a chunk that only shows its ground. */
        private final NativeTerrainAccess.ReferencedStructures structures;
        private NativeTerrainAccess.PlacedContent placed = NativeTerrainAccess.PlacedContent.NONE;

        Replacement(TerrainChunk terrain, NativeTerrainAccess.ReferencedStructures structures) {
            this.terrain = terrain;
            this.structures = structures;
        }
    }

    public InPlaceChunkRegenerator(World world, TicketHolder tickets, Engine engine, VolmitSender sender, int centerChunkX, int centerChunkZ, int radius) {
        this.world = world;
        this.tickets = tickets;
        this.engine = (IrisEngine) engine;
        this.sender = sender;
        this.player = sender.player();
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        this.radius = radius;
    }

    public void start() {
        if (RegenerationService.start(engine.getWorld().identity(), centerChunkX, centerChunkZ, radius,
                area -> new RegenerationPass<>(engine, this, area), this::report)) {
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
    public RegenerationPass.Held hold(int x, int z) {
        NativeSavedChunkRequest request = tickets.requestSaved(x, z);
        return new RegenerationPass.Held() {
            @Override
            public CompletableFuture<Boolean> loaded() {
                return request.chunk().thenApply(Objects::nonNull);
            }

            @Override
            public CompletableFuture<?> light() {
                return request.light();
            }

            @Override
            public void close() {
                request.close();
            }
        };
    }

    @Override
    public RegenerationPass.Buffer<Replacement> buffer(int x, int z) throws Exception {
        CompletableFuture<Replacement> pending = RegenerationService.onOwner(task -> schedule(x, z, task), () -> {
            TerrainChunk terrain = TerrainChunk.create(world);
            return INMS.get().referencedStructures(world.getChunkAt(x, z, false))
                    .thenApply(structures -> new Replacement(terrain, structures));
        });
        return view(pending.get(60, TimeUnit.SECONDS));
    }

    @Override
    public RegenerationPass.Buffer<Replacement> buffer() {
        return view(new Replacement(TerrainChunk.create(world), null));
    }

    @Override
    public NativeTerrainAccess.ReplacedGround ground(int x, int z, Supplier<Replacement> terrain) {
        return INMS.get().replacedGround(world, x, z, () -> terrain.get().terrain);
    }

    private static RegenerationPass.Buffer<Replacement> view(Replacement replacement) {
        return new RegenerationPass.Buffer<>(replacement, new ChunkDataHunkView(replacement.terrain.getChunkData()),
                new TerrainChunkBiomeHunkView(replacement.terrain));
    }

    @Override
    public void content(int x, int z, Replacement buffer, RegenerationPass.Surroundings<NativeTerrainAccess.ReplacedGround> surroundings) {
        inContext(() -> buffer.placed = INMS.get().placeContent(buffer.structures, new NativeTerrainAccess.ReplacedSurroundings() {
            @Override
            public NativeTerrainAccess.ReplacedGround ground(int x, int z) {
                return surroundings.at(x, z);
            }

            @Override
            public void within(int x, int z, Runnable work) {
                surroundings.within(x, z, () -> inContext(work));
            }
        }));
    }

    private void inContext(Runnable work) {
        try (IrisContext.Scope context = IrisContext.open(engine, engine.getGenerationSessionId(), null)) {
            work.run();
        }
    }

    @Override
    public void schedule(int x, int z, Runnable task) {
        if (!J.runRegion(world, x, z, task)) throw new IllegalStateException("Region rejected regeneration at " + x + "," + z);
    }

    @Override
    public void apply(int chunkX, int chunkZ, Replacement buffer, RegenerationPass.Receipt receipt, Runnable install,
                      IrisEngine.GenerationRuntimeBinding scratch) {
        Chunk chunk = world.getChunkAt(chunkX, chunkZ, false);
        ChunkSnapshot previous = chunk.getChunkSnapshot(false, false, false);
        Runnable restoreBiomes = INMS.get().rememberBiomes(chunk);
        Entity[] entities = chunk.getEntities();
        var tiles = chunk.getTileEntities();
        try {
            INMS.get().resetBlockEntities(chunk);
            applyTerrain(chunk, buffer.terrain, previous);
            install.run();
            buffer.placed.writeTo(chunk);
            EngineBukkitOps.updateChunk(engine, chunk, engine.getMantle().getMantle());
            if (receipt != null) {
                var data = chunk.getPersistentDataContainer();
                data.set(NamespacedKey.fromString(NativeTerrainReceiptStorage.STRUCTURE_ACTIVATION_KEY),
                        PersistentDataType.LONG, receipt.activation());
                data.set(NamespacedKey.fromString(NativeTerrainReceiptStorage.NBT_KEY),
                        PersistentDataType.BYTE_ARRAY, receipt.bytes());
                INMS.get().markUnsaved(chunk);
            }
        } catch (Throwable failure) {
            INMS.get().resetBlockEntities(chunk);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = world.getMinHeight(); y < world.getMaxHeight(); y++) {
                        chunk.getBlock(x, y, z).setBlockData(previous.getBlockData(x, y, z), false);
                    }
                }
            }
            restoreBiomes.run();
            for (var tile : tiles) tile.update(true, false);
            throw failure;
        }
        for (Entity entity : entities) {
            if (!(entity instanceof Player)) entity.remove();
        }
        try {
            buffer.placed.addEntities();
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Entities of regenerated chunk " + chunkX + "," + chunkZ + " are missing", failure);
        }
        world.refreshChunk(chunkX, chunkZ);
    }

    private void applyTerrain(Chunk chunk, TerrainChunk buffer, ChunkSnapshot previous) {
        if (!INMS.get().applyChunkBlocks(chunk, buffer)) {
            applyBlockDiffs(chunk, previous, buffer.getChunkData(), world.getMinHeight(), world.getMaxHeight());
        }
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
