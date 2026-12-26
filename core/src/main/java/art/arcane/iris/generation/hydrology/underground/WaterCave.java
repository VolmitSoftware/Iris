package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.PersistedCodes;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * A cave with water of its own. A grotto stands at sea level throughout; the water of a sinking river only ever falls on its way down.
 * Heights count from the bottom of the world.
 *
 * @param riverId the river that runs into the cave, or 0 for the sea
 * @param fluid   the fluid profile of the water
 * @param biome   the cave biome that paints the cave, or empty for the biomes around it
 * @param arms    the passages; the first one holds the mouth
 * @param tunnel  the dry way on into other caves, or null
 * @param plugs   sorted cells that stay rock
 */
public record WaterCave(long id, Kind kind, long riverId, String fluid, String biome, float roughness, List<Arm> arms, List<Hole> holes,
                        Tunnel tunnel, long[] plugs) {
    public WaterCave {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(biome, "biome");
        arms = List.copyOf(arms);
        holes = List.copyOf(holes);
        if (arms.isEmpty()) {
            throw new IllegalArgumentException("Water cave " + id + " has no passage");
        }
    }

    public enum Kind {
        GROTTO(0, HydrologyFeatureType.GROTTO),
        SINKING_RIVER(1, HydrologyFeatureType.SINKING_RIVER);

        private static final PersistedCodes<Kind> CODES = PersistedCodes.of(Kind.class, Kind::code);

        private final int code;
        private final HydrologyFeatureType feature;

        Kind(int code, HydrologyFeatureType feature) {
            this.code = code;
            this.feature = feature;
        }

        public HydrologyFeatureType feature() {
            return feature;
        }

        public int code() {
            return code;
        }

        public static Kind fromCode(int code) {
            return CODES.decode(code);
        }
    }

    /**
     * One winding passage, described at stations along its middle.
     *
     * @param mouth  the station where the passage reaches the shore or leaves its river
     * @param level  height of the water
     * @param centre height at which the passage is widest; the water height, or more where the floor climbs out of the water
     * @param roof   blocks from the centre up to the roof
     * @param floor  blocks from the centre down to the floor
     */
    public record Arm(int mouth, float[] xs, float[] zs, int[] level, float[] centre, float[] halfWidth, float[] roof, float[] floor) {
        public Arm {
            int points = xs.length;
            if (points < 2 || zs.length != points || level.length != points || centre.length != points || halfWidth.length != points
                    || roof.length != points || floor.length != points) {
                throw new IllegalArgumentException("A water cave passage needs at least 2 stations with equal profile lengths, got " + points);
            }
            if (mouth < 0 || mouth >= points) {
                throw new IllegalArgumentException("Mouth station " + mouth + " lies outside the " + points + " stations of its passage");
            }
            for (int point = 0; point < points; point++) {
                if (halfWidth[point] <= 0f || roof[point] <= 0f || floor[point] <= 0f) {
                    throw new IllegalArgumentException("Water cave passage has an empty profile at station " + point);
                }
                if (point > 0 && level[point] > level[point - 1]) {
                    throw new IllegalArgumentException("Water rises from " + level[point - 1] + " to " + level[point] + " at station " + point);
                }
            }
        }

        public int last() {
            return xs.length - 1;
        }

        long retainedBytes() {
            return HeapBytes.object(HeapBytes.references(7L) + Integer.BYTES) + HeapBytes.of(xs) + HeapBytes.of(zs) + HeapBytes.of(level)
                    + HeapBytes.of(centre) + HeapBytes.of(halfWidth) + HeapBytes.of(roof) + HeapBytes.of(floor);
        }

        @Override
        public boolean equals(Object object) {
            return object instanceof Arm other && mouth == other.mouth && Arrays.equals(xs, other.xs) && Arrays.equals(zs, other.zs)
                    && Arrays.equals(level, other.level) && Arrays.equals(centre, other.centre) && Arrays.equals(halfWidth, other.halfWidth)
                    && Arrays.equals(roof, other.roof) && Arrays.equals(floor, other.floor);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(xs) + Arrays.hashCode(zs);
        }
    }

    /** An opening from the roof to the sky. */
    public record Hole(float x, float z, float radius, int top) {
    }

    /** A dry passage. {@code floor} is the height of the lowest open block at each station. */
    public record Tunnel(float[] xs, float[] zs, float[] floor, float halfWidth, float height) {
        public Tunnel {
            if (xs.length < 2 || zs.length != xs.length || floor.length != xs.length) {
                throw new IllegalArgumentException("A dry tunnel needs at least 2 stations with equal lengths, got " + xs.length);
            }
        }

        long retainedBytes() {
            return HeapBytes.object(HeapBytes.references(3L) + 2L * Float.BYTES) + HeapBytes.of(xs) + HeapBytes.of(zs) + HeapBytes.of(floor);
        }

        @Override
        public boolean equals(Object object) {
            return object instanceof Tunnel other && Arrays.equals(xs, other.xs) && Arrays.equals(zs, other.zs) && Arrays.equals(floor, other.floor)
                    && Float.compare(halfWidth, other.halfWidth) == 0 && Float.compare(height, other.height) == 0;
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(xs) + Arrays.hashCode(zs);
        }
    }

    @Override
    public boolean equals(Object object) {
        return object instanceof WaterCave other && id == other.id && kind == other.kind && riverId == other.riverId && fluid.equals(other.fluid)
                && biome.equals(other.biome) && Float.compare(roughness, other.roughness) == 0 && arms.equals(other.arms)
                && holes.equals(other.holes) && Objects.equals(tunnel, other.tunnel) && Arrays.equals(plugs, other.plugs);
    }

    @Override
    public int hashCode() {
        return 31 * Long.hashCode(id) + arms.hashCode();
    }

    public WaterCave plugged(long[] cells) {
        return new WaterCave(id, kind, riverId, fluid, biome, roughness, arms, holes, tunnel, cells);
    }

    public WaterCave leadingOn(Tunnel way) {
        return new WaterCave(id, kind, riverId, fluid, biome, roughness, arms, holes, way, plugs);
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(7L) + 2L * Long.BYTES + Float.BYTES) + HeapBytes.list(arms.size())
                + HeapBytes.list(holes.size()) + holes.size() * HeapBytes.object(3L * Float.BYTES + Integer.BYTES) + HeapBytes.of(plugs)
                + (tunnel == null ? 0L : tunnel.retainedBytes());
        for (Arm arm : arms) {
            bytes += arm.retainedBytes();
        }
        return bytes;
    }

    static long plug(int x, int y, int z) {
        return (x + 0x4000000L) << 38 | (z + 0x4000000L) << 12 | y & 0xFFFL;
    }

    boolean plugged(int x, int y, int z) {
        return plugs.length > 0 && Arrays.binarySearch(plugs, plug(x, y, z)) >= 0;
    }

    public Arm main() {
        return arms.getFirst();
    }

    public int mouthX() {
        return (int) Math.floor(main().xs()[main().mouth()]);
    }

    public int mouthZ() {
        return (int) Math.floor(main().zs()[main().mouth()]);
    }

    /** Height of the water at the mouth. */
    public int mouthLevel() {
        return main().level()[main().mouth()];
    }

    boolean enters(ClosedGround ground) {
        int[] bounds = bounds();
        return ground != ClosedGround.NONE && ground.touches(bounds[0], bounds[1], bounds[2], bounds[3]);
    }

    /** The smallest box of columns the cave can touch, as min x, min z, max x, max z. */
    public int[] bounds() {
        float minX = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;
        for (Arm arm : arms) {
            for (int point = 0; point < arm.xs().length; point++) {
                float reach = WaterCaveShape.horizontalReach(arm.halfWidth()[point], roughness);
                minX = Math.min(minX, arm.xs()[point] - reach);
                maxX = Math.max(maxX, arm.xs()[point] + reach);
                minZ = Math.min(minZ, arm.zs()[point] - reach);
                maxZ = Math.max(maxZ, arm.zs()[point] + reach);
            }
        }
        if (tunnel != null) {
            float reach = WaterCaveShape.tunnelReach(tunnel);
            for (int point = 0; point < tunnel.xs().length; point++) {
                minX = Math.min(minX, tunnel.xs()[point] - reach);
                maxX = Math.max(maxX, tunnel.xs()[point] + reach);
                minZ = Math.min(minZ, tunnel.zs()[point] - reach);
                maxZ = Math.max(maxZ, tunnel.zs()[point] + reach);
            }
        }
        return new int[]{(int) Math.floor(minX), (int) Math.floor(minZ), (int) Math.ceil(maxX), (int) Math.ceil(maxZ)};
    }

    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        int[] bounds = bounds();
        return bounds[0] <= maxX && bounds[2] >= minX && bounds[1] <= maxZ && bounds[3] >= minZ;
    }
}
