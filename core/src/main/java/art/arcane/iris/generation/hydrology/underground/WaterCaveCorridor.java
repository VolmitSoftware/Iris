package art.arcane.iris.generation.hydrology.underground;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * How freely other caves may open the blocks of one chunk next to water caves: not at all beside and below the water or under the floor
 * of a dry tunnel, and as they like above. Heights count from the bottom of the world.
 */
public final class WaterCaveCorridor {
    /** Blocks beyond {@link WaterCave#bounds()} at which other caves are free again. */
    public static final int REACH = 11;
    public static final WaterCaveCorridor NONE = new WaterCaveCorridor(0, new float[0]);

    private static final double CLOSED = 3D;
    /** Blocks of rock that stay under the floor of a dry tunnel. */
    private static final double RIB = 2D;
    /** Blocks below that floor at which other caves are free again. */
    private static final double RIB_REACH = 4D;
    /** The rib gives way faster to the sides, so that it leaves the cave at the end of the tunnel open. */
    private static final double RIB_SIDE = 1.5D;
    private static final double WALL_ROUGH = 0.9D;
    private static final double WALL_WARP = 0.5D;
    private static final double FLOOR_ROUGH = 0.6D;
    private static final double TOP_NOISE = 1.5D;
    private static final double TOP_WAVE = 7D;
    private static final long SALT_TOP = 0x57434F5252L;
    /** The water behind the lip of a fall may stand this many stations further on, see {@link WaterCaveShape#head}. */
    private static final int LIP_STATIONS = 2;
    private static final int COLUMNS = 256;

    private final int minY;
    private final int maxY;
    private final float[] openness;

    private WaterCaveCorridor(int minY, float[] openness) {
        this.minY = minY;
        this.maxY = minY + openness.length / COLUMNS - 1;
        this.openness = openness;
    }

    /** @param caves every water cave within {@link #REACH} of the chunk, in any order */
    public static WaterCaveCorridor of(Collection<WaterCave> caves, int chunkX, int chunkZ) {
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        List<Stretch> stretches = stretches(caves, minX, minZ);
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (Stretch stretch : stretches) {
            low = Math.min(low, (int) Math.floor(Math.min(stretch.startUnderside(), stretch.endUnderside()) - 0.5D - stretch.reach()));
            high = Math.max(high, stretch.highest());
        }
        low = Math.max(low, 0);
        if (high < low) {
            return NONE;
        }
        float[] openness = new float[(high - low + 1) * COLUMNS];
        Arrays.fill(openness, 1f);
        boolean closes = false;
        for (Stretch stretch : stretches) {
            closes |= stretch.close(openness, low, minX, minZ);
        }
        return closes ? new WaterCaveCorridor(low, openness) : NONE;
    }

    private static List<Stretch> stretches(Collection<WaterCave> caves, int minX, int minZ) {
        List<Stretch> stretches = new ArrayList<>();
        for (WaterCave cave : caves) {
            for (WaterCave.Arm arm : cave.arms()) {
                for (int segment = 0; segment < arm.last(); segment++) {
                    Stretch stretch = new Stretch(arm.xs()[segment], arm.zs()[segment], arm.xs()[segment + 1], arm.zs()[segment + 1],
                            wall(cave, arm, segment), wall(cave, arm, segment + 1), underside(cave, arm, segment), underside(cave, arm, segment + 1),
                            level(arm, segment), cave);
                    if (stretch.reaches(minX, minZ)) {
                        stretches.add(stretch);
                    }
                }
            }
            WaterCave.Tunnel way = cave.tunnel();
            double wall = way == null ? 0D : WaterCaveShape.tunnelReach(way) - 1D;
            // The last step of the way lies in the cave it leads to.
            for (int segment = 0; way != null && segment < way.xs().length - 2; segment++) {
                Stretch stretch = new Stretch(way.xs()[segment], way.zs()[segment], way.xs()[segment + 1], way.zs()[segment + 1],
                        wall, wall, way.floor()[segment], way.floor()[segment + 1], 0, null);
                if (stretch.reaches(minX, minZ)) {
                    stretches.add(stretch);
                }
            }
        }
        return stretches;
    }

    /**
     * The straight part of a passage between two stations.
     *
     * @param water the cave whose water stands at {@code level}, or null in a dry tunnel, which only keeps the rock it runs on
     */
    private record Stretch(float startX, float startZ, float endX, float endZ, double startWall, double endWall, double startUnderside,
                           double endUnderside, int level, WaterCave water) {
        private double reach() {
            return water == null ? RIB_REACH : REACH;
        }

        private boolean reaches(int minX, int minZ) {
            double out = Math.max(startWall, endWall) + reach();
            return Math.min(startX, endX) - out <= minX + 15 && Math.max(startX, endX) + out >= minX
                    && Math.min(startZ, endZ) - out <= minZ + 15 && Math.max(startZ, endZ) + out >= minZ;
        }

        private int highest() {
            return (int) Math.floor(water == null ? Math.max(startUnderside, endUnderside) + 0.5D : level + 1D + TOP_NOISE);
        }

        private boolean close(float[] openness, int minY, int minX, int minZ) {
            boolean closes = false;
            double dx = (double) endX - startX;
            double dz = (double) endZ - startZ;
            double squaredLength = dx * dx + dz * dz;
            for (int column = 0; column < COLUMNS; column++) {
                int x = minX + (column >> 4);
                int z = minZ + (column & 15);
                double fromX = x - startX;
                double fromZ = z - startZ;
                double share = squaredLength <= 0D ? 0D : Math.clamp((fromX * dx + fromZ * dz) / squaredLength, 0D, 1D);
                double outX = fromX - share * dx;
                double outZ = fromZ - share * dz;
                double beside = Math.max(0D, Math.sqrt(outX * outX + outZ * outZ) - startWall - share * (endWall - startWall));
                if (beside >= reach()) {
                    continue;
                }
                double underside = startUnderside + share * (endUnderside - startUnderside);
                int top;
                if (water == null) {
                    underside = Math.round(underside);
                    top = (int) underside - 1;
                } else {
                    top = (int) Math.floor(level + 1D + topNoise(water, x, z));
                }
                for (int y = Math.max(minY, (int) Math.floor(underside - reach())); y <= top; y++) {
                    double below = Math.max(0D, underside - y);
                    float open = water == null ? ease(Math.max(below, 1D + RIB_SIDE * beside), RIB, RIB_REACH)
                            : ease(Math.sqrt(beside * beside + below * below), CLOSED, REACH);
                    int cell = (y - minY) * COLUMNS + column;
                    if (open < openness[cell]) {
                        openness[cell] = open;
                        closes = true;
                    }
                }
            }
            return closes;
        }
    }

    /** How far the walls of a cave reach from its middle line. */
    static double wall(WaterCave cave, WaterCave.Arm arm, int station) {
        return arm.halfWidth()[station] * (1D + WALL_ROUGH * cave.roughness()) + WALL_WARP * WaterCaveShape.warp(cave.roughness());
    }

    private static double underside(WaterCave cave, WaterCave.Arm arm, int station) {
        return arm.centre()[station] - arm.floor()[station] * (1D + FLOOR_ROUGH * cave.roughness());
    }

    private static int level(WaterCave.Arm arm, int segment) {
        return arm.level()[Math.max(0, segment - LIP_STATIONS)];
    }

    private static double topNoise(WaterCave cave, int x, int z) {
        return TOP_NOISE * 0.5D * (1D + Math.clamp(CaveNoise.at(cave.id() + SALT_TOP, x, z, TOP_WAVE), -1D, 1D));
    }

    private static float ease(double distance, double closed, double reach) {
        double share = Math.clamp((distance - closed) / (reach - closed), 0D, 1D);
        return (float) (share * share * (3D - 2D * share));
    }

    /** Whether no block of the chunk is held closed. */
    public boolean empty() {
        return openness.length == 0;
    }

    /** Whether a block at this height may be held closed. */
    public boolean closesAt(int y) {
        return y >= minY && y <= maxY;
    }

    /** From 0, where rock stays, to 1, where the corridor has no say. */
    public double openness(int localX, int y, int localZ) {
        return closesAt(y) ? openness[(y - minY) * COLUMNS + (localX << 4 | localZ)] : 1D;
    }
}
