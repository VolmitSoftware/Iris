package art.arcane.iris.testsupport;

import art.arcane.iris.generation.land.LandPlan;

/** Land of another dimension in boxes of blocks. The ground on both sides stays as it is. */
public final class BoxLand implements LandPlan {
    private static final int DRY = 16;

    private final int border;
    private final Box[] boxes;

    public BoxLand(int border, Box... boxes) {
        this.border = border;
        this.boxes = boxes;
    }

    /** All corners count. */
    public record Box(int minX, int minZ, int maxX, int maxZ) {
        private boolean holds(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        private int outside(int fromX, int fromZ, int toX, int toZ) {
            return (int) Math.ceil(Math.hypot(Math.max(0, Math.max(minX - toX, fromX - maxX)), Math.max(0, Math.max(minZ - toZ, fromZ - maxZ))));
        }

        private int inside(int x, int z) {
            return 1 + Math.min(Math.min(x - minX, maxX - x), Math.min(z - minZ, maxZ - z));
        }
    }

    @Override
    public int border() {
        return border;
    }

    @Override
    public Reach reach(int chunkX, int chunkZ) {
        int x = chunkX << 4;
        int z = chunkZ << 4;
        if (touches(x, z, x + 15, z + 15)) {
            for (int column = 0; column < 256; column++) {
                if (owner(x + (column & 15), z + (column >> 4)) == IRIS) {
                    return Reach.MIXED;
                }
            }
            return Reach.LAND;
        }
        return nearest(x, z, x + 15, z + 15) <= border ? Reach.BESIDE : Reach.IRIS;
    }

    @Override
    public int owner(int blockX, int blockZ) {
        for (Box box : boxes) {
            if (box.holds(blockX, blockZ)) {
                return 0;
            }
        }
        return IRIS;
    }

    @Override
    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        return nearest(minX, minZ, maxX, maxZ) == 0;
    }

    @Override
    public int distance(int blockX, int blockZ) {
        int distance = 0;
        for (Box box : boxes) {
            distance = box.holds(blockX, blockZ) ? Math.max(distance, box.inside(blockX, blockZ)) : distance;
        }
        distance = distance == 0 ? nearest(blockX, blockZ, blockX, blockZ) : distance;
        return distance > border ? Integer.MAX_VALUE : distance;
    }

    @Override
    public int shift(int blockX, int blockZ) {
        return 0;
    }

    @Override
    public double irisHeight(int blockX, int blockZ, double natural) {
        return natural;
    }

    @Override
    public double waterWeight(int blockX, int blockZ) {
        return owner(blockX, blockZ) == IRIS ? Math.clamp((distance(blockX, blockZ) - 1D) / (DRY - 1D), 0D, 1D) : 0D;
    }

    private int nearest(int minX, int minZ, int maxX, int maxZ) {
        int nearest = Integer.MAX_VALUE;
        for (Box box : boxes) {
            nearest = Math.min(nearest, box.outside(minX, minZ, maxX, maxZ));
        }
        return nearest;
    }
}
