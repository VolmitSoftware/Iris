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
            if (cup.x() + cup.radius() > minX && cup.x() - cup.radius() < maxX
                    && cup.z() + cup.radius() > minZ && cup.z() - cup.radius() < maxZ) {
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

        private double phase(int shift) {
            return ((seed >>> shift) & 0xffffL) * (Math.TAU / 65536D);
        }

        // Route channels against the unmodified catchment. Shape the bank when the finer
        // pond survey resolves the spill, water level and connected wet footprint.
        float drainageFloorAt(int px, int pz) {
            return floorAt(px, pz, 0f);
        }

        float floorAt(int px, int pz) {
            return floorAt(px, pz, roundness);
        }

        private float floorAt(int px, int pz, float strength) {
            long dx = px - x;
            long dz = pz - z;
            long squared = dx * dx + dz * dz;
            if (squared >= (long) radius * radius) {
                return Float.POSITIVE_INFINITY;
            }
            double distance = Math.sqrt(squared);
            double edge = radius;
            if (strength > 0 && distance > 0) {
                double angle = Math.atan2(dz, dx);
                double oval = Math.cos(2 * angle + phase(0));
                double cove = Math.sin(3 * angle + phase(16));
                double detail = Math.cos(5 * angle + phase(32));
                double inset = 0.5 + 0.24 * oval + 0.17 * cove + 0.09 * detail;
                edge -= Math.min(0.28, 0.46 * strength) * radius * inset;
                if (distance >= edge) return Float.POSITIVE_INFINITY;
            }
            double bowl = Math.min(1D, (edge - distance) / Math.min(WALL, edge));
            return (float) (rim - depth * bowl);
        }
    }
}
