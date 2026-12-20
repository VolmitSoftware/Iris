/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris.modded.command;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.modded.ModdedBlockBuffer;
import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.history.RegenerationPass;
import art.arcane.iris.world.pregen.PregenSavedChunkStatus;
import art.arcane.iris.world.runtime.RegenerationProgress;
import art.arcane.iris.world.runtime.RegenerationService;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeChunkRegeneration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTerrainReceipts;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.concurrent.TimeUnit;

final class ModdedRegen implements RegenerationPass.Platform<ModdedBlockBuffer> {
    private final NativeCommandSource source;
    private final NativeWorld level;
    private final IrisModdedChunkGenerator generator;
    private final IrisEngine engine;
    private final PregenSavedChunkStatus saved;
    private long lastReport;

    private ModdedRegen(NativeCommandSource source, NativeWorld level, IrisModdedChunkGenerator generator, IrisEngine engine) {
        this.source = source;
        this.level = level;
        this.generator = generator;
        this.engine = engine;
        saved = PregenSavedChunkStatus.fromWorld(engine.getWorld().worldFolder().toPath());
    }

    static int start(NativeCommandSource source, NativeWorld level, IrisModdedChunkGenerator generator,
                     IrisEngine engine, NativeProtocolPlayer player, int radius) {
        var job = new ModdedRegen(source, level, generator, engine);
        if (!RegenerationService.start(engine.getWorld().identity(), player.blockX() >> 4, player.blockZ() >> 4,
                radius, () -> new RegenerationPass<>(engine, job), job::report)) {
            IrisModdedCommands.fail(source, RegenerationProgress.busy(level.name()));
            return 0;
        }
        IrisModdedCommands.ok(source, IrisLanguage.plain(RuntimeProgressMessages.REGEN_WARNING));
        return 1;
    }

    private void report(RegenerationService.Progress progress) {
        long now = System.nanoTime();
        if (progress.state() == RegenerationService.State.RUNNING && progress.processed() > 0
                && now - lastReport < TimeUnit.SECONDS.toNanos(2)) return;
        lastReport = now;
        if (progress.failure() != null) ModdedIrisLog.error("Iris regeneration failed", progress.failure());
        source.execute(() -> {
            if (progress.failure() == null) IrisModdedCommands.ok(source, RegenerationProgress.describe(progress));
            else IrisModdedCommands.fail(source, RegenerationProgress.describe(progress));
        });
    }

    @Override
    public boolean exists(int x, int z) throws Exception {
        return saved.isFull(x, z) || RegenerationService.onOwner(source::execute, () -> level.isChunkLoaded(x, z));
    }

    @Override
    public RegenerationPass.Buffer<ModdedBlockBuffer> buffer(int x, int z) {
        int height = engine.getHeight();
        var blocks = new ModdedBlockBuffer(height, IrisPlatforms.get().registries().air());
        return new RegenerationPass.Buffer<>(blocks, blocks, Hunk.newArrayHunk(16, height, 16));
    }

    @Override
    public void schedule(int x, int z, Runnable task) {
        source.execute(task);
    }

    @Override
    public boolean apply(int x, int z, ModdedBlockBuffer blocks, RegenerationPass.Receipt receipt, Runnable install,
                         IrisEngine.GenerationRuntimeBinding scratch) {
        if (!level.isChunkLoaded(x, z) && !saved.isFull(x, z)) return false;
        var world = ((ModdedPlatformWorld) level).level();
        var chunk = world.getChunk(x, z);
        Runnable restoreSections = RegenerationSections.capture((ModdedPlatformWorld) level, x, z);
        var tiles = new java.util.ArrayList<>(chunk.getBlockEntities().values());
        var live = engine.getActiveGenerationRuntimeBinding();
        try (var scope = engine.openGenerationRuntimeScope(scratch)) {
            new NativeChunkRegeneration(level).apply(new NativeChunkRegeneration.Replacement(x, z,
                    engine.getMinHeight(), engine.getHeight(), blocks::rawOrNull, generator.regenBiomeResolver()), () -> {
                try (var active = engine.openGenerationRuntimeScope(live)) {
                    install.run();
                    generator.updateRegeneratedChunk(engine.getMantle().getMantle(), x, z);
                }
            });
            if (receipt != null) {
                NativeTerrainReceipts.persistStructureActivation(chunk, receipt.activation());
                NativeTerrainReceipts.persist(chunk, receipt.bytes());
            }
            return true;
        } catch (Throwable failure) {
            restoreSections.run();
            for (var pos : new java.util.ArrayList<>(chunk.getBlockEntities().keySet())) chunk.removeBlockEntity(pos);
            for (var tile : tiles) {
                tile.clearRemoved();
                chunk.setBlockEntity(tile);
            }
            throw failure;
        }
    }
}
