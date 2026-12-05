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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/** Builds the noise explorer's sources: the built-in noise styles, and the generators or palettes of a loaded pack. */
final class NoiseSourceCatalog {
    static final int GENERATOR_SEED_SALT = 3245;
    private static final String OVERLAY_NOISE_ID = "dimension:overlay";

    private NoiseSourceCatalog() {
    }

    static List<NoiseSource> fixed(LongFunction<NoiseProvider> customFactory, String customName) {
        List<NoiseSource> sources = new ArrayList<>();
        if (customFactory != null && customName != null) {
            sources.add(new NoiseSource(
                    "custom:" + customName,
                    customName,
                    customName,
                    NoiseCategory.CUSTOM,
                    true,
                    (sourceSeed, depth) -> NoiseSource.Loaded.of(customFactory.apply(sourceSeed))
            ));
        }
        for (NoiseStyle style : NoiseStyle.values()) {
            sources.add(new NoiseSource(
                    "style:" + style.name(),
                    formatName(style.name()),
                    style.name(),
                    NoiseCategory.of(style),
                    true,
                    (sourceSeed, depth) -> {
                        CNG noise = style.create(new RNG(sourceSeed));
                        return NoiseSource.Loaded.of((x, z) -> noise.noise(x, z));
                    }
            ));
        }
        return List.copyOf(sources);
    }

    // A custom generator opens on itself; otherwise the explorer opens on plain simplex noise.
    static NoiseSource initialSource(List<NoiseSource> fixedSources, boolean preferCustom) {
        if (preferCustom) {
            for (NoiseSource source : fixedSources) {
                if (source.category() == NoiseCategory.CUSTOM) {
                    return source;
                }
            }
        }
        for (NoiseSource source : fixedSources) {
            if (source.id().equals("style:SIMPLEX")) {
                return source;
            }
        }
        return fixedSources.isEmpty() ? null : fixedSources.get(0);
    }

    static List<NoiseSource> packGenerators(Engine engine) {
        List<NoiseSource> sources = new ArrayList<>();
        NoiseSource overlayNoise = overlayNoise(engine);
        if (overlayNoise != null) {
            sources.add(overlayNoise);
        }
        IrisData data = engine.getData();
        String[] keys = data.getGeneratorLoader().getPossibleKeys();
        if (keys == null || keys.length == 0) {
            return List.copyOf(sources);
        }
        Arrays.sort(keys);
        for (String key : keys) {
            sources.add(new NoiseSource(
                    "pack:" + key,
                    formatName(key),
                    key,
                    NoiseCategory.PACK_GENERATORS,
                    true,
                    (sourceSeed, depth) -> loadPackGenerator(data, key, sourceSeed)
            ));
        }
        return List.copyOf(sources);
    }

    // Palette layers always use the world's terrain seed: they share their cached noise with the running world.
    static List<NoiseSource> packPalettes(Engine engine, Supplier<BlockTextures> blockTextures) {
        IrisData data = engine.getData();
        String[] keys = data.getBiomeLoader().getPossibleKeys();
        if (keys == null || keys.length == 0) {
            return List.of();
        }
        Arrays.sort(keys);
        List<NoiseSource> sources = new ArrayList<>();
        for (String key : keys) {
            IrisBiome biome = data.getBiomeLoader().load(key);
            if (biome == null) {
                continue;
            }
            for (PaletteCatalog.PaletteSummary summary : PaletteCatalog.summarizePalettes(key, biome)) {
                BiomePalette palette = summary.palette();
                sources.add(new NoiseSource(
                        palette.id(),
                        summary.text(),
                        key,
                        NoiseCategory.PACK_PALETTES,
                        false,
                        (sourceSeed, depth) -> {
                            PaletteLayerPreview preview = PaletteLayerPreview.load(engine, palette, depth, blockTextures.get());
                            return new NoiseSource.Loaded(preview::sample, preview, null);
                        }
                ));
            }
        }
        return List.copyOf(sources);
    }

    private static NoiseSource.Loaded loadPackGenerator(IrisData data, String key, long sourceSeed) {
        IrisGenerator generator = data.getGeneratorLoader().load(key);
        if (generator == null) {
            throw new IllegalStateException("Pack generator not found: " + key);
        }
        long mixedSeed = new RNG(sourceSeed).nextParallelRNG(GENERATOR_SEED_SALT).lmax();
        PackRuntime runtime = data.standalonePackRuntime();
        return NoiseSource.Loaded.of((x, z) -> generator.getHeight(runtime, x, z, mixedSeed));
    }

    /**
     * The dimension's overlay noise, summed the way the world adds it: heights in blocks above the fluid, with the
     * world's own seed. In hybrid terrain it is the base terrain itself.
     */
    private static NoiseSource overlayNoise(Engine engine) {
        List<IrisShapedGeneratorStyle> overlay = engine.getDimension().getOverlayNoise();
        if (overlay.isEmpty()) {
            return null;
        }
        NoiseSource.BlockRange range = new NoiseSource.BlockRange(
                overlay.stream().mapToInt(IrisShapedGeneratorStyle::getMin).sum(),
                overlay.stream().mapToInt(IrisShapedGeneratorStyle::getMax).sum());
        return new NoiseSource(OVERLAY_NOISE_ID, "Overlay noise", "overlay noise", NoiseCategory.PACK_GENERATORS, false,
                (sourceSeed, depth) -> {
                    ProceduralStream<Double> stream = engine.getComplex().getOverlayStream();
                    return new NoiseSource.Loaded(stream::get, null, range);
                });
    }

    private static String formatName(String rawName) {
        if (rawName == null || rawName.isEmpty()) {
            return "Unnamed";
        }
        String lower = rawName.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
