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
import art.arcane.iris.modded.regeneration.RegenerationSnapshot;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.history.RegenerationPass;
import art.arcane.iris.world.runtime.RegenerationProgress;
import art.arcane.iris.world.runtime.RegenerationService;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeChunkRegeneration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeRegenerationRegion;
import art.arcane.volmlib.nativelib.minecraft26_2.terrain.NativeFeatureReplay;
import art.arcane.volmlib.nativelib.minecraft26_2.terrain.NativeReplacedGround;
import art.arcane.volmlib.nativelib.minecraft26_2.terrain.NativeSavedChunk;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

final class ModdedRegen implements RegenerationPass.Platform<ModdedRegen.Replacement, NativeReplacedGround> {
    private final NativeCommandSource source;
    private final NativeWorld level;
    private final IrisModdedChunkGenerator generator;
    private final IrisEngine engine;
    private final NativeChunkRegeneration regeneration;
    private long lastReport;

    /** The region is missing in a chunk that only shows its ground. */
    static final class Replacement {
        private final ModdedBlockBuffer blocks;
        private final NativeRegenerationRegion region;

        private Replacement(ModdedBlockBuffer blocks, NativeRegenerationRegion region) {
            this.blocks = blocks;
            this.region = region;
        }
    }

    private ModdedRegen(NativeCommandSource source, NativeWorld level, IrisModdedChunkGenerator generator, IrisEngine engine) {
        this.source = source;
        this.level = level;
        this.generator = generator;
        this.engine = engine;
        regeneration = new NativeChunkRegeneration(level);
    }

    static int start(NativeCommandSource source, NativeWorld level, IrisModdedChunkGenerator generator,
                     IrisEngine engine, NativeProtocolPlayer player, int radius) {
        var job = new ModdedRegen(source, level, generator, engine);
        if (!RegenerationService.start(engine.getWorld().identity(), player.blockX() >> 4, player.blockZ() >> 4,
                radius, area -> new RegenerationPass<>(engine, job, area), job::report)) {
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
    public RegenerationPass.Held hold(int x, int z) {
        NativeSavedChunk chunk = regeneration.hold(x, z);
        return new RegenerationPass.Held() {
            @Override
            public CompletableFuture<Boolean> loaded() {
                return chunk.loaded();
            }

            @Override
            public CompletableFuture<?> light() {
                return chunk.light();
            }

            @Override
            public void close() {
                chunk.close();
            }
        };
    }

    @Override
    public RegenerationPass.Buffer<Replacement> buffer(int x, int z) throws Exception {
        return buffer(regeneration.open(x, z).get(60, TimeUnit.SECONDS));
    }

    @Override
    public RegenerationPass.Buffer<Replacement> buffer() {
        return buffer(null);
    }

    @Override
    public NativeReplacedGround ground(int x, int z, Supplier<Replacement> terrain) {
        return generator.regeneratedGround(level, x, z, () -> terrain.get().blocks);
    }

    private RegenerationPass.Buffer<Replacement> buffer(NativeRegenerationRegion region) {
        int height = engine.getHeight();
        ModdedBlockBuffer blocks = new ModdedBlockBuffer(height, IrisPlatforms.get().registries().air());
        return new RegenerationPass.Buffer<>(new Replacement(blocks, region), blocks, Hunk.newArrayHunk(16, height, 16));
    }

    @Override
    public void content(int x, int z, Replacement replacement, RegenerationPass.Surroundings<NativeReplacedGround> surroundings) {
        generator.fillRegeneratedChunk(replacement.region, replacement.blocks, new NativeFeatureReplay.Surroundings() {
            @Override
            public NativeReplacedGround ground(int x, int z) {
                return surroundings.at(x, z);
            }

            @Override
            public void within(int x, int z, Runnable work) {
                surroundings.within(x, z, () -> generator.regenerating(work));
            }
        });
    }

    @Override
    public void schedule(int x, int z, Runnable task) {
        source.execute(task);
    }

    @Override
    public void apply(int x, int z, Replacement replacement, RegenerationPass.Receipt receipt, Runnable install,
                      IrisEngine.GenerationRuntimeBinding scratch) {
        var snapshot = new RegenerationSnapshot(level, x, z);
        try {
            regeneration.apply(replacement.region, install,
                    () -> generator.updateRegeneratedChunk(engine.getMantle().getMantle(), x, z));
            if (receipt != null) {
                snapshot.persist(receipt.activation(), receipt.bytes());
            }
        } catch (Throwable failure) {
            snapshot.restore();
            throw failure;
        }
    }
}
