package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.Basin;
import art.arcane.iris.generation.hydrology.grid.DemGrid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class CupSet {
    public static final CupSet EMPTY = new CupSet(List.of());

    private final List<Cup> cups;

    CupSet(List<Cup> cups) {
        this.cups = List.copyOf(cups);
    }

    public int size() {
        return cups.size();
    }

    List<Cup> within(int minX, int minZ, int maxX, int maxZ) {
        List<Cup> near = new ArrayList<>();
        for (Cup cup : cups) {
            double reach = cup.reach();
            if (cup.x() + reach > minX && cup.x() - reach < maxX && cup.z() + reach > minZ && cup.z() - reach < maxZ) {
                near.add(cup);
            }
        }
        return near;
    }

    PondKind kind(DemGrid raw, Basin basin) {
        PondKind kind = PondKind.NATURAL;
        for (Cup cup : cups) {
            int cell = cellOf(raw, cup);
            if (cell >= 0 && Arrays.binarySearch(basin.cells(), cell) >= 0) {
                if (cup.chained()) {
                    return PondKind.CHAINED;
                }
                kind = PondKind.SEEDED;
            }
        }
        return kind;
    }

    private static int cellOf(DemGrid raw, Cup cup) {
        int offsetX = cup.x() - raw.originX();
        int offsetZ = cup.z() - raw.originZ();
        if (Math.floorMod(offsetX, raw.cell()) != 0 || Math.floorMod(offsetZ, raw.cell()) != 0) {
            return -1;
        }
        int i = Math.floorDiv(offsetX, raw.cell());
        int j = Math.floorDiv(offsetZ, raw.cell());
        if (i < 0 || j < 0 || i >= raw.width() || j >= raw.depth()) {
            return -1;
        }
        return j * raw.width() + i;
    }

    record Cup(int x, int z, int radius, float rim, int depth, boolean chained, long seed, float roundness) {
        private static final int WALL = 4;
        /** Blocks the shore draws in for every block that the ground stands above the rim. */
        private static final double FOLLOW = 0.5D;
        /** Blocks the shore draws in for every block that the ground lies under the rim. */
        private static final double LIP = 4D;
        /** The widest bays and the deepest coves, as shares of the radius that are apart. */
        private static final double SWING = 0.7D;
        private static final double BAYS = 0.36D;

        private double swing() {
            return Math.min(SWING, 1.4D * roundness);
        }

        double reach() {
            return radius * (1D + BAYS * swing());
        }

        private double phase(int shift) {
            return ((seed >>> shift) & 0xffffL) * (Math.TAU / 65536D);
        }

        // Route channels against the unmodified catchment. Shape the bank when the finer
        // pond survey resolves the spill, water level and connected wet footprint.
        float drainageFloorAt(int px, int pz) {
            double distance = Math.hypot(px - x, pz - z);
            return distance < radius ? bowl(distance, radius) : Float.POSITIVE_INFINITY;
        }

        /** @param ground the natural ground there, whose contours the shore follows */
        float floorAt(int px, int pz, float ground) {
            double swing = swing();
            if (swing == 0D || px == x && pz == z) {
                return drainageFloorAt(px, pz);
            }
            // Inset is non-negative and the ground correction can only shrink the rim.
            // Leave a margin for rounding at the extremum of the three waves.
            double dx = px - x;
            double dz = pz - z;
            double limit = reach() + 1e-6D;
            if (dx * dx + dz * dz > limit * limit) {
                return Float.POSITIVE_INFINITY;
            }
            double distance = Math.hypot(dx, dz);
            double angle = Math.atan2(dz, dx);
            double inset = 0.5D + 0.22D * Math.cos(2D * angle + phase(0)) + 0.17D * Math.sin(3D * angle + phase(16)) + 0.11D * Math.cos(5D * angle + phase(32));
            double edge = radius * (1D + swing * (BAYS - inset)) - (ground > rim ? FOLLOW * (ground - rim) : LIP * (rim - ground));
            return distance < edge ? bowl(distance, edge) : Float.POSITIVE_INFINITY;
        }

        private float bowl(double distance, double edge) {
            return (float) (rim - depth * Math.min(1D, (edge - distance) / Math.min(WALL, edge)));
        }
    }
}
