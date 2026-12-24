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

package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.image.IrisImageMap;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Snippet("style")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("A gen style")
@Data
public class IrisGeneratorStyle {
    public static final int MAX_FRACTURE_DEPTH = 32;
    public static final double MIN_SCALE = 0.00001D;
    public static final double MIN_EXPONENT = 0.01562D;
    public static final double MAX_EXPONENT = 64D;
    public static final int MIN_OCTAVES = 1;
    public static final int MAX_OCTAVES = 16;
    public static final double MIN_CELLULAR_FREQUENCY = 0D;
    public static final int MIN_CACHE_SIZE = 0;
    public static final int MAX_CACHE_SIZE = 8192;
    @Description("The base noise style. Used when neither expression nor imageMap is set; a failed expression also falls back to this style, except one that names an unknown engine stream, which fails the pack load.")
    private NoiseStyle style = NoiseStyle.FLAT;

    @MinNumber(MIN_CELLULAR_FREQUENCY)
    @Description("If set above 0, this style will be cellularized")
    private double cellularFrequency = 0;

    @Description("Cell zooms")
    private double cellularZoom = 1;
    @MinNumber(MIN_SCALE)
    @Description("Feature size multiplier. Built-in coherent noise uses a 64-block base scale; 2 doubles feature size.")
    private double zoom = 1;
    @Description("Instead of using the style property, use a custom expression to represent this style.")
    @RegistryListResource(IrisExpression.class)
    private String expression = null;
    @Description("Use an Image map instead of a generated value")
    @RegistryListResource(IrisImageMap.class)
    private String imageMap = null;
    @MinNumber(MIN_SCALE)
    @Description("The Output multiplier. Only used if parent is fracture.")
    private double multiplier = 1;
    @Description("Apply a generator to the coordinate field fed into this parent generator. I.e. Distort your generator with another generator.")
    private IrisGeneratorStyle fracture = null;
    @MinNumber(MIN_EXPONENT)
    @MaxNumber(MAX_EXPONENT)
    @Description("The exponent")
    private double exponent = 1;
    @MinNumber(MIN_OCTAVES)
    @MaxNumber(MAX_OCTAVES)
    @Description("Layers of detail. Every octave adds the same noise at half the size and half the strength, and costs about as much as the first. Multiplies the octaves a style already has, up to 16. FLAT, STATIC, expressions and image maps have no octaves.")
    private int octaves = 1;
    @MinNumber(MIN_CACHE_SIZE)
    @MaxNumber(MAX_CACHE_SIZE)
    @Description("If the cache size is set above 0, this generator will be cached")
    private int cacheSize = 0;
    @Description("Rolls this noise from the world seed and this number, so every style with the same seed shares one noise. Child biomes, palettes and decorator placement read a seeded style flat in blocks: zoom is its only scale, so a layer's zoom, childShrinkFactor and the decorator's extra zoom don't apply.")
    private Long seed = null;

    public IrisGeneratorStyle(NoiseStyle s) {
        this.style = s;
    }

    public IrisGeneratorStyle zoomed(double z) {
        this.zoom = z;
        return this;
    }

    public CNG createNoCache(RNG rng, NoiseRuntime runtime) {
        return createNoCache(rng, runtime, 1, 0, false);
    }

    /**
     * Whether this style can share an expression generator across caller seeds within a pack runtime.
     */
    public boolean canShareExpressionGenerator(IrisData data) {
        return expression != null && canShareExpressionGenerator(data, new HashSet<>());
    }

    private boolean canShareExpressionGenerator(IrisData data, Set<String> activeExpressions) {
        if (getClass() != IrisGeneratorStyle.class || expression == null || data == null
                || fracture != null || cellularFrequency != 0D || cacheSize != 0
                || !activeExpressions.add(expression)) {
            return false;
        }

        try {
            ResourceLoader<IrisExpression> loader = data.getExpressionLoader();
            IrisExpression source = loader == null ? null : loader.load(expression);
            if (source == null || source.getClass() != IrisExpression.class
                    || source.getVariables() == null || source.getFunctions() == null) {
                return false;
            }
            for (IrisExpressionLoad variable : source.getVariables()) {
                if (variable.getEngineValue() != null || variable.getEngineStreamValue() != null
                        || (variable.getStyleValue() != null
                        && !variable.getStyleValue().canShareExpressionGenerator(data, activeExpressions))) {
                    return false;
                }
            }
            for (IrisExpressionFunction function : source.getFunctions()) {
                if (function.getEngineStreamValue() != null || function.getStyleValue() == null
                        || !function.getStyleValue().canShareExpressionGenerator(data, activeExpressions)) {
                    return false;
                }
            }
            return true;
        } finally {
            activeExpressions.remove(expression);
        }
    }

    public CNG createScaledGenerator(RNG rng, NoiseRuntime runtime, double scaleFactor) {
        return createNoCache(rng, runtime).bake().scale(scaleFactor).bake();
    }

    public CNG createForLayer(RNG rng, NoiseRuntime runtime, int octaveMultiplier) {
        return createNoCache(rng, runtime, Math.clamp(octaveMultiplier, MIN_OCTAVES, MAX_OCTAVES), 0, false);
    }

    public CNG createForPrebake(RNG rng, NoiseRuntime runtime, int fallbackCacheSize) {
        return createNoCache(rng, runtime, 1, Math.max(0, fallbackCacheSize), true);
    }


    private int imageMapHash() {
        if (imageMap == null) {
            return 0;
        }

        return imageMap.hashCode();
    }

    private int hash() {
        int unseededHash = Objects.hash(expression, imageMapHash(), multiplier, fracture != null ? fracture.hash() : 0, exponent, octaves, cacheSize, zoom, cellularZoom, cellularFrequency, style == null ? null : style.name());
        return isSeeded() ? Objects.hash(unseededHash, seed) : unseededHash;
    }

    public boolean isSeeded() {
        return seed != null;
    }

    /** The random a style is built from: the caller's, or for a seeded style one rolled from its seed and the world seed. */
    public RNG rollFor(RNG callerRandom, NoiseRuntime runtime) {
        if (!isSeeded()) {
            return callerRandom;
        }

        return new RNG(rolledSeed(runtime));
    }

    private long rolledSeed(NoiseRuntime runtime) {
        return splitMix(runtime.worldSeed() ^ splitMix(seed));
    }

    // Spreads nearby seed numbers far apart; Iris's own seed forking only adds.
    private static long splitMix(long value) {
        long mixed = value + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }

    public int prebakeSignature() {
        return hash();
    }

    private CNG createNoCache(RNG callerRandom, NoiseRuntime runtime, int octaveMultiplier, int fallbackCacheSize,
                              boolean quietCacheLog) {
        RNG rng = rollFor(callerRandom, runtime);
        requirePositiveFinite("zoom", zoom);
        requirePositiveFinite("exponent", exponent);
        if (octaves < MIN_OCTAVES || octaves > MAX_OCTAVES) {
            throw new IllegalArgumentException("octaves must be between " + MIN_OCTAVES + " and " + MAX_OCTAVES);
        }
        if (!Double.isFinite(cellularFrequency) || cellularFrequency < MIN_CELLULAR_FREQUENCY) {
            throw new IllegalArgumentException("cellularFrequency must be finite and nonnegative");
        }
        if (cellularFrequency > 0D) {
            requirePositiveFinite("cellularZoom", cellularZoom);
        }
        if (fracture != null) {
            requirePositiveFinite("fracture.multiplier", fracture.getMultiplier());
        }
        CNG cng = null;
        long sourceStamp = 0L;
        if (getExpression() != null) {
            IrisExpression e = runtime.loadExpression(getExpression());
            if (e != null) {
                cng = new CNG(rng, new ExpressionNoise(rng, runtime.expression(e)), 1D, 1).bake();
                sourceStamp = Integer.toUnsignedLong(Objects.hash(getExpression(),
                        e.getLoadFile() == null ? 0L : e.getLoadFile().lastModified()));
            }
        } else if (getImageMap() != null) {
            ImageNoise imageNoise = runtime.loadImage(getImageMap());
            cng = new CNG(rng, imageNoise, 1D, 1).bake();
            sourceStamp = Integer.toUnsignedLong(imageNoise.getContentHash().hashCode());
        }

        if (cng == null) {
            cng = (style != null ? style : NoiseStyle.FLAT).create(rng).bake();
        }

        cng = cng.oct(Math.clamp((long) cng.getOct() * octaves * octaveMultiplier, MIN_OCTAVES, MAX_OCTAVES))
                .pow(cng.getPower() * exponent);

        if (fracture != null) {
            cng.fractureWith(fracture.createNoCache(rng.nextParallelRNG(2934), runtime, 1,
                    fallbackCacheSize, quietCacheLog), fracture.getMultiplier());
        }

        if (cellularFrequency > 0) {
            cng = cng.cellularize(rng.nextParallelRNG(884466), cellularFrequency).scale(1D / cellularZoom).bake();
        }

        cng.zoom(zoom);

        int effectiveCacheSize = cacheSize > 0 ? cacheSize : Math.max(0, fallbackCacheSize);
        if (effectiveCacheSize > 0) {
            cng = runtime.cached(cng, new StyleCache(effectiveCacheSize, hash(), rng.getSeed(), octaveMultiplier,
                    sourceStamp, quietCacheLog));
        }

        return cng;
    }

    public double warp(RNG rng, NoiseRuntime runtime, double value, double... coords) {
        return create(rng, runtime).noise(coords) + value;
    }

    /** The generator this runtime shares for this style and seed. */
    public CNG create(RNG rng, NoiseRuntime runtime) {
        return create(rng.getSeed(), runtime);
    }

    public CNG create(long callerSeed, NoiseRuntime runtime) {
        return runtime.styleGenerator(this, isSeeded() ? rolledSeed(runtime) : callerSeed);
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean isFlat() {
        return expression == null && imageMap == null && (style == null || style.equals(NoiseStyle.FLAT));
    }

    public double getMaxFractureDistance() {
        return multiplier;
    }

    private static void requirePositiveFinite(String field, double value) {
        if (!Double.isFinite(value) || value <= 0D || !Double.isFinite(1D / value)) {
            throw new IllegalArgumentException(field + " must be finite and positive");
        }
    }
}
