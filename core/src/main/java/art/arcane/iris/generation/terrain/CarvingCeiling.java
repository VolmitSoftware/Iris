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

    private double offset(int x, int z) {
        return variation * (0.76 * noise.noiseSigned(x * 1.1, z * 1.1)
                + 0.24 * noise.noiseSigned(x * 5.3, z * 5.3));
    }

    // Reuse the nominal band lookup (including its child limits) on both sides.
    // Small 3D patches interleave the palettes along the rolling edge.
    int lookupY(int x, int y, int z) {
        if (y > level + variation || y < level - variation) return y;
        double edge = offset(x, z) + variation * 0.32 * noise.noiseSigned(x * 11.0, y * 16.0, z * 11.0);
        return y <= level + Math.round(Math.clamp(edge, -variation, variation))
                ? Math.min(y, level) : level + 1;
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
