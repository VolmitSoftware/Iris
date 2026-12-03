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

package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedTable;
import art.arcane.volmlib.util.noise.CNG;

/**
 * What one engine derives from an {@link IrisBiomePaletteLayer}: the block selection and depth generators of the
 * seeds that sample it. A column walk asks for one layer seed per depth, so the layer table holds the layer's whole
 * thickness for a few parent seeds instead of rebuilding a generator on every depth step.
 */
public final class PaletteLayerRuntime {
    private static final int LAYER_SEED_CAPACITY = 32;
    private static final int LAYER_RECENT_SLOTS = 32;
    private static final int MAX_LAYER_RECENT_SLOTS = 4096;
    private static final int PARENT_SEEDS_PER_LAYER = 4;
    private static final int HEIGHT_SEED_CAPACITY = 32;

    private final PackRuntime runtime;
    private final SeedTable<CNG> layerGenerators;
    private final SeedTable<CNG> heightGenerators;
    private final boolean shareGenerator;

    public PaletteLayerRuntime(IrisBiomePaletteLayer layer, PackRuntime runtime) {
        this.runtime = runtime;
        IrisGeneratorStyle style = layer.getStyle();
        // A seeded style rolls from its own seed and the world seed, never the caller's, so every depth builds the same noise.
        this.shareGenerator = style != null
                && (style.isSeeded() || style.canShareExpressionGenerator(runtime.data()));
        int depthSeeds = Math.max(1, Math.max(layer.getMinHeight(), layer.getMaxHeight()));
        this.layerGenerators = new SeedTable<>(Math.max(LAYER_SEED_CAPACITY, depthSeeds * PARENT_SEEDS_PER_LAYER),
                recentSlots(depthSeeds), seed -> layer.createLayerGenerator(seed, runtime));
        this.heightGenerators = new SeedTable<>(HEIGHT_SEED_CAPACITY, IrisBiomePaletteLayer::createHeightGenerator);
    }

    /** The scope this runtime was built in, whose pack data resolves the layer's palette. */
    public PackRuntime packRuntime() {
        return runtime;
    }

    public CNG layerGenerator(long seed) {
        return layerGenerators.get(shareGenerator ? 0L : seed);
    }

    public CNG heightGenerator(long seed) {
        return heightGenerators.get(seed);
    }

    /** Consecutive depth seeds land in distinct slots when the slot count covers the thickness. */
    private static int recentSlots(int depthSeeds) {
        int covering = Integer.highestOneBit(Math.min(depthSeeds, MAX_LAYER_RECENT_SLOTS) - 1) << 1;
        return Math.clamp(covering, LAYER_RECENT_SLOTS, MAX_LAYER_RECENT_SLOTS);
    }
}
