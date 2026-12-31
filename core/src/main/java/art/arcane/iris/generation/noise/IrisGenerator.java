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

import art.arcane.iris.generation.runtime.GenerationCounter;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.interpolation.IrisInterpolation;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CellGenerator;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Represents a composite generator of noise gens")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisGenerator extends IrisRegistrant {
    public static final int MIN_SURFACE_DETAIL = 0;
    public static final int MAX_SURFACE_DETAIL = 1;
    private static final int SURFACE_GRID = 6;
    private static final int SURFACE_CACHE_STRIPES = 16;
    private static final int SURFACE_CACHE_STRIPE_SIZE = 1024;

    @MinNumber(0.001)
    @Description("The zoom or frequency.")
    private double zoom = 1;
    @MinNumber(0)
    @Description("The opacity, essentially a multiplier on the output.")
    private double opacity = 1;
    @MinNumber(MIN_SURFACE_DETAIL)
    @MaxNumber(MAX_SURFACE_DETAIL)
    @Description("Fine terrain detail retained around bilinear interpolation of the original noise on a 6-block grid. 1 preserves the original noise; 0.5 halves the sub-grid residual. Original grid heights, feature sizes and height ranges stay unchanged.")
    private double surfaceDetail = 1;
    @Description("Multiply the compsites instead of adding them")
    private boolean multiplicitive = false;
    @MinNumber(0.001)
    @Description("Curves the combined composite value (0-1) as value^exponent before opacity. Above 1 flattens lows and sharpens peaks, below 1 does the opposite. Unlike the exponent on a single noise generator, this acts on the combined result of all composites.")
    private double exponent = 1;
    @MinNumber(0.001)
    @Description("The size of the cell fractures")
    private double cellFractureZoom = 1D;
    @MinNumber(0)
    @Description("Cell Fracture Coordinate Shuffling")
    private double cellFractureShuffle = 12D;
    @Description("The height of fracture cells. Set to 0 to disable")
    private double cellFractureHeight = 0D;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("How big are the cells (X,Z) relative to the veins that touch them. Between 0 and 1. 0.1 means thick veins, small cells.")
    private double cellPercentSize = 0.75D;
    @Description("The offset to shift this noise x")
    private double offsetX = 0;
    @Description("The offset to shift this noise z")
    private double offsetZ = 0;
    @Required
    @Description("The seed for this generator")
    private long seed = 1;
    @Required
    @Description("How far and how smoothly the height range of this generator fades into biomes that give it another range or do not use it. Every generator keeps its own range and noise, whatever interpolator the others use")
    private IrisInterpolator interpolator = new IrisInterpolator();
    @MinNumber(0)
    @MaxNumber(8192)
    @Description("Cliff Height Max. Disable with 0 for min and max")
    private double cliffHeightMax = 0;
    @MinNumber(0)
    @MaxNumber(8192)
    @Description("Cliff Height Min. Disable with 0 for min and max")
    private double cliffHeightMin = 0;
    @ArrayType(min = 1, type = IrisNoiseGenerator.class)
    @Description("The list of noise gens this gen contains.")
    private KList<IrisNoiseGenerator> composite = new KList<>();
    @Description("The noise gen for cliff height.")
    private IrisNoiseGenerator cliffHeightGenerator = new IrisNoiseGenerator();

    public double getMax() {
        return opacity;
    }

    public boolean hasCliffs() {
        return cliffHeightMax > 0;
    }

    CellGenerator buildCellGenerator(long seed) {
        CellGenerator created = new CellGenerator(new RNG(seed + 239466));
        created.setShuffle(getCellFractureShuffle());
        return created;
    }

    public <T> T fit(NoiseRuntime runtime, T[] v, long superSeed, double rx, double rz) {
        if (v.length == 0) {
            return null;
        }

        if (v.length == 1) {
            return v[0];
        }

        return v[fit(runtime, 0, v.length - 1, superSeed, rx, rz)];
    }

    public <T> T fit(NoiseRuntime runtime, List<T> v, long superSeed, double rx, double rz) {
        if (v.size() == 0) {
            return null;
        }

        if (v.size() == 1) {
            return v.get(0);
        }

        return v.get(fit(runtime, 0, v.size() - 1, superSeed, rx, rz));
    }

    public int fit(NoiseRuntime runtime, int min, int max, long superSeed, double rx, double rz) {
        if (min == max) {
            return min;
        }

        double noise = getHeight(runtime, rx, rz, superSeed);

        return (int) Math.round(IrisInterpolation.lerp(min, max, noise));
    }

    public int fit(NoiseRuntime runtime, double min, double max, long superSeed, double rx, double rz) {
        if (min == max) {
            return (int) Math.round(min);
        }

        double noise = getHeight(runtime, rx, rz, superSeed);

        return (int) Math.round(IrisInterpolation.lerp(min, max, noise));
    }

    public double getHeight(NoiseRuntime runtime, double rx, double rz, long superSeed) {
        return getHeight(runtime, rx, 0, rz, superSeed, true);
    }


    public double getHeight(NoiseRuntime runtime, double rx, double ry, double rz, long superSeed) {
        return getHeight(runtime, rx, ry, rz, superSeed, false);
    }

    public double getHeight(NoiseRuntime runtime, double rx, double ry, double rz, long superSeed, boolean no3d) {
        requireValidSurfaceDetail(surfaceDetail);
        requireValidExponent();
        if (composite.isEmpty()) {
            return 0D;
        }
        if (surfaceDetail == 1D) {
            return sampleHeight(rx, rz, superSeed, runtime);
        }
        return surfaceHeight(rx, rz, superSeed, runtime);
    }

    public boolean supportsBatch() {
        if (getClass() != IrisGenerator.class || !validSurfaceDetail(surfaceDetail)) {
            return false;
        }
        for (IrisNoiseGenerator layer : composite) {
            if (!layer.supportsBatch()) {
                return false;
            }
        }
        return !hasCliffs() || cliffHeightGenerator.supportsBatch();
    }

    public GeneratorProgram compileProgram(NoiseRuntime runtime, long superSeed) {
        requireValidSurfaceDetail(surfaceDetail);
        requireValidExponent();
        if (!supportsBatch()) {
            throw new IllegalStateException("Generator " + getLoadKey() + " cannot be compiled into a batch program");
        }
        int hc = (int) ((cliffHeightMin * 10) + 10 + cliffHeightMax * getSeed() + offsetX + offsetZ);
        NoiseLayerProgram[] layers = new NoiseLayerProgram[composite.size()];
        double totalOpacity = 0D;
        for (int index = 0; index < layers.length; index++) {
            IrisNoiseGenerator layer = composite.get(index);
            layers[index] = layer.compileProgram(getSeed() + superSeed + hc, runtime);
            if (!multiplicitive) {
                totalOpacity += layer.getOpacity();
            }
        }
        double cliffSeed = (double) (superSeed + 294596 + hc) - 34857;
        NoiseLayerProgram cliffs = hasCliffs()
                ? cliffHeightGenerator.compileProgram((long) (getSeed() + cliffSeed + hc), runtime)
                : null;
        return new GeneratorProgram(this, superSeed, layers, totalOpacity, cliffs, runtime);
    }

    static boolean cachedSurface(SurfaceCacheStripe[] stripes, double x, double z, long superSeed, double[] target, int index) {
        long key = ((long) (int) x << 32) | ((int) z & 0xffffffffL);
        long mixed = surfaceMix(key);
        double cached = stripes[(int) mixed & (SURFACE_CACHE_STRIPES - 1)]
                .get(key, superSeed, (int) (mixed >>> 4) & (SURFACE_CACHE_STRIPE_SIZE - 1));
        if (Double.isNaN(cached)) {
            return false;
        }
        target[index] = cached;
        return true;
    }

    static void storeSurface(SurfaceCacheStripe[] stripes, double x, double z, long superSeed, double height) {
        long key = ((long) (int) x << 32) | ((int) z & 0xffffffffL);
        long mixed = surfaceMix(key);
        stripes[(int) mixed & (SURFACE_CACHE_STRIPES - 1)]
                .put((int) (mixed >>> 4) & (SURFACE_CACHE_STRIPE_SIZE - 1), key, superSeed, height);
    }

    private static long surfaceMix(long key) {
        long mixed = key ^ (key >>> 33);
        mixed *= 0xff51afd7ed558ccdL;
        mixed ^= mixed >>> 33;
        return mixed;
    }

    private double surfaceHeight(double rx, double rz, long superSeed, NoiseRuntime runtime) {
        SurfaceCacheStripe[] stripes = runtime.generator(this).surfaceStripes();
        double lowerX = Math.floor(rx / SURFACE_GRID) * SURFACE_GRID;
        double lowerZ = Math.floor(rz / SURFACE_GRID) * SURFACE_GRID;
        double dx = (rx - lowerX) / SURFACE_GRID;
        double dz = (rz - lowerZ) / SURFACE_GRID;
        double northWest = cachedSurfaceHeight(lowerX, lowerZ, superSeed, stripes, runtime);
        if (dx == 0D && dz == 0D) {
            return northWest;
        }
        double north = dx == 0D ? northWest : IrisInterpolation.lerp(northWest,
                cachedSurfaceHeight(lowerX + SURFACE_GRID, lowerZ, superSeed, stripes, runtime), dx);
        double smooth = north;
        if (dz != 0D) {
            double southWest = cachedSurfaceHeight(lowerX, lowerZ + SURFACE_GRID, superSeed, stripes, runtime);
            double south = dx == 0D ? southWest : IrisInterpolation.lerp(southWest,
                    cachedSurfaceHeight(lowerX + SURFACE_GRID, lowerZ + SURFACE_GRID, superSeed, stripes, runtime), dx);
            smooth = IrisInterpolation.lerp(north, south, dz);
        }
        return surfaceDetail == 0D ? smooth
                : smooth + (sampleHeight(rx, rz, superSeed, runtime) - smooth) * surfaceDetail;
    }

    private double sampleHeight(double rx, double rz, long superSeed, NoiseRuntime runtime) {
        int hc = (int) ((cliffHeightMin * 10) + 10 + cliffHeightMax * getSeed() + offsetX + offsetZ);
        double h = multiplicitive ? 1 : 0;
        double tp = 0;
        double sampleX = (rx + offsetX) / zoom;
        double sampleZ = (rz + offsetZ) / zoom;

        if (composite.size() == 1) {
            if (multiplicitive) {
                h *= composite.get(0).getNoise(getSeed() + superSeed + hc, sampleX, sampleZ, runtime);
            } else {
                tp += composite.get(0).getOpacity();
                h += composite.get(0).getNoise(getSeed() + superSeed + hc, sampleX, sampleZ, runtime);
            }
        } else {
            for (IrisNoiseGenerator i : composite) {
                if (multiplicitive) {
                    h *= i.getNoise(getSeed() + superSeed + hc, sampleX, sampleZ, runtime);
                } else {
                    tp += i.getOpacity();
                    h += i.getNoise(getSeed() + superSeed + hc, sampleX, sampleZ, runtime);
                }
            }
        }

        double combined = multiplicitive ? h : h / tp;
        double v = applyExponent(combined, exponent) * opacity;

        if (Double.isNaN(v)) {
            v = 0;
        }

        v = hasCliffs() ? cliff(runtime, rx, rz, v, superSeed + 294596 + hc) : v;
        v = hasCellCracks() ? cell(runtime, rx, rz, v, superSeed + 48622 + hc) : v;

        return v;
    }

    static double applyExponent(double value, double exponent) {
        if (exponent == 1) {
            return value;
        }

        return value < 0 ? -Math.pow(-value, exponent) : Math.pow(value, exponent);
    }

    public static void requireValidSurfaceDetail(double detail) {
        if (!validSurfaceDetail(detail)) {
            throw new IllegalArgumentException("Generator surfaceDetail must be between " + MIN_SURFACE_DETAIL + " and "
                    + MAX_SURFACE_DETAIL + ", got " + detail);
        }
    }

    private static boolean validSurfaceDetail(double detail) {
        return detail >= MIN_SURFACE_DETAIL && detail <= MAX_SURFACE_DETAIL;
    }

    private void requireValidExponent() {
        if (!Double.isFinite(exponent) || exponent <= 0D) {
            throw new IllegalArgumentException("Generator exponent must be finite and above 0");
        }
    }

    private double cachedSurfaceHeight(double x, double z, long superSeed, SurfaceCacheStripe[] stripes, NoiseRuntime runtime) {
        if (x != (int) x || z != (int) z) {
            return sampleHeight(x, z, superSeed, runtime);
        }
        long key = ((long) (int) x << 32) | ((int) z & 0xffffffffL);
        long mixed = surfaceMix(key);
        SurfaceCacheStripe stripe = stripes[(int) mixed & (SURFACE_CACHE_STRIPES - 1)];
        int slot = (int) (mixed >>> 4) & (SURFACE_CACHE_STRIPE_SIZE - 1);
        double cached = stripe.get(key, superSeed, slot);
        if (!Double.isNaN(cached)) {
            return cached;
        }
        double height = sampleHeight(x, z, superSeed, runtime);
        stripe.put(slot, key, superSeed, height);
        return height;
    }

    static SurfaceCacheStripe[] createSurfaceStripes() {
        SurfaceCacheStripe[] stripes = new SurfaceCacheStripe[SURFACE_CACHE_STRIPES];
        for (int i = 0; i < stripes.length; i++) {
            stripes[i] = new SurfaceCacheStripe();
        }
        return stripes;
    }

    public double cell(NoiseRuntime runtime, double rx, double rz, double v, double superSeed) {
        double fractureX = rx / getCellFractureZoom();
        double fractureZ = rz / getCellFractureZoom();
        return runtime.generator(this).cellGenerator(getSeed() + 46222).getDistance(fractureX, fractureZ) > getCellPercentSize() ? (v * getCellFractureHeight()) : v;
    }

    private boolean hasCellCracks() {
        return getCellFractureHeight() != 0;
    }

    public double getCliffHeight(NoiseRuntime runtime, double rx, double rz, double superSeed) {
        int hc = (int) ((cliffHeightMin * 10) + 10 + cliffHeightMax * getSeed() + offsetX + offsetZ);
        double sampleX = (rx + offsetX) / zoom;
        double sampleZ = (rz + offsetZ) / zoom;
        double h = cliffHeightGenerator.getNoise((long) (getSeed() + superSeed + hc), sampleX, sampleZ, runtime);
        return IrisInterpolation.lerp(cliffHeightMin, cliffHeightMax, h);
    }

    public double cliff(NoiseRuntime runtime, double rx, double rz, double v, double superSeed) {
        double cliffHeight = getCliffHeight(runtime, rx, rz, superSeed - 34857);
        return (Math.round((v * 255D) / cliffHeight) * cliffHeight) / 255D;
    }

    @Override
    public String getFolderName() {
        return "generators";
    }

    @Override
    public String getTypeName() {
        return "Generator";
    }

    static final class SurfaceCacheStripe {
        private static final VarHandle LONG = MethodHandles.arrayElementVarHandle(long[].class);
        // Each slot holds a version, coordinate, seed and the raw height bits. An odd
        // version belongs to a writer. Races are misses, never waits on another chunk.
        private final long[] entries = new long[SURFACE_CACHE_STRIPE_SIZE * 4];

        private double get(long key, long seed, int slot) {
            int at = slot * 4;
            long version = (long) LONG.getAcquire(entries, at);
            if (version != 0 && (version & 1) == 0 && entries[at + 1] == key && entries[at + 2] == seed) {
                long bits = entries[at + 3];
                // Finish reading all three fields before checking for a concurrent overwrite.
                VarHandle.acquireFence();
                if (version == (long) LONG.getOpaque(entries, at)) {
                    if (GenerationCounter.ENABLED) GenerationCounter.SURFACE_CACHE_HITS.increment();
                    return Double.longBitsToDouble(bits);
                }
            }
            if (GenerationCounter.ENABLED) GenerationCounter.SURFACE_CACHE_MISSES.increment();
            return Double.NaN;
        }

        private void put(int slot, long key, long seed, double height) {
            int at = slot * 4;
            long version = (long) LONG.getOpaque(entries, at);
            if ((version & 1) != 0 || Double.isNaN(height) || !LONG.compareAndSet(entries, at, version, version + 1)) {
                return;
            }
            boolean evicted = GenerationCounter.ENABLED && version != 0
                    && (entries[at + 1] != key || entries[at + 2] != seed);
            entries[at + 1] = key;
            entries[at + 2] = seed;
            entries[at + 3] = Double.doubleToRawLongBits(height);
            LONG.setRelease(entries, at, version + 2);
            if (evicted) GenerationCounter.SURFACE_CACHE_EVICTIONS.increment();
        }
    }
}
