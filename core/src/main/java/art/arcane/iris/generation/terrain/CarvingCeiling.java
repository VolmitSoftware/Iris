package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;

/** The exposed upper edge of the highest dimension carving band, in absolute world coordinates. */
public final class CarvingCeiling {
    private final int level;
    private final int variation;
    private final NoiseGenerator noise;

    CarvingCeiling(int level, int variation, long seed) {
        this.level = level;
        this.variation = variation;
        noise = NoiseType.SIMPLEX.create(seed ^ 0x632BE59BD9B4E019L);
    }

    static CarvingCeiling create(Engine engine, IrisDimension dimension) {
        int variation = dimension.getCarvingCeilingVariation();
        if (variation <= 0 || dimension.getCarving() == null) return null;
        int top = Integer.MIN_VALUE;
        for (var entry : dimension.getCarving()) {
            if (entry == null || !entry.isEnabled()) continue;
            if (entry.getWorldYRange() == null) return null;
            top = Math.max(top, (int) Math.floor(entry.getWorldYRange().getMax()));
        }
        return top == Integer.MIN_VALUE ? null
                : new CarvingCeiling(top, Math.min(variation, 128), engine.getSeedManager().getCarve());
    }

    public int level() {
        return level;
    }

    public int variation() {
        return variation;
    }

    double offset(int x, int z) {
        return variation * (0.76 * noise.noiseSigned(x * 1.1, z * 1.1)
                + 0.24 * noise.noiseSigned(x * 5.3, z * 5.3));
    }

    // Reuse the nominal band lookup (including its child limits) on both sides.
    // Small 3D patches interleave the palettes along the rolling edge.
    int lookupY(int x, int y, int z) {
        return reaches(y) ? lookupY(x, y, z, offset(x, z)) : y;
    }

    /** Whether the edge may lie at this height; the band lookup is left as it is everywhere else. */
    boolean reaches(int y) {
        return y <= level + variation && y >= level - variation;
    }

    /**
     * Keeps the heights that lie like this one to the edge of a column with this {@link #offset}. Returns whether they look
     * up their own band; the others all look up the same height.
     */
    boolean narrow(HeightBand band, int y, double offset) {
        double roughness = variation * 0.32;
        int surelyBelow = (int) edge(offset - roughness);
        int surelyAbove = (int) edge(offset + roughness) + 1;
        if (y <= surelyBelow) {
            boolean own = y <= level;
            band.narrow(own ? Integer.MIN_VALUE : level + 1, own ? Math.min(surelyBelow, level) : surelyBelow);
            return own;
        }
        if (y < surelyAbove) {
            band.narrow(y, y);
            return false;
        }
        boolean own = y > level + variation;
        band.narrow(own ? level + variation + 1 : surelyAbove, own ? Integer.MAX_VALUE : level + variation);
        return own;
    }

    /** {@link #lookupY(int, int, int)} at a height the edge {@link #reaches}, with the {@link #offset} of the column. */
    int lookupY(int x, int y, int z, double offset) {
        double roughness = variation * 0.32;
        // Most heights lie farther from the edge than the 3D noise can move it.
        if (y <= edge(offset - roughness)) return Math.min(y, level);
        if (y > edge(offset + roughness)) return level + 1;
        return y <= edge(offset + roughness * noise.noiseSigned(x * 11.0, y * 16.0, z * 11.0))
                ? Math.min(y, level) : level + 1;
    }

    private long edge(double offset) {
        return level + Math.round(Math.clamp(offset, -variation, variation));
    }

    /** Give each adjoining cave a little space to close beyond the local biome edge. */
    public int[] limits(int x, int z, int bottom, boolean lowerBand) {
        int[] limits = new int[256];
        for (int i = 0; i < limits.length; i++) {
            int center = level - bottom + (int) Math.round(offset(x + (i >> 4), z + (i & 15)));
            int overlap = Math.min(8, variation / 3);
            limits[i] = lowerBand ? Math.min(level - bottom + variation, center + overlap)
                    : Math.max(level - bottom + 1 - variation, center + 1 - overlap);
        }
        return limits;
    }
}
