package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.grid.Basin;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;

import java.util.Arrays;
import java.util.BitSet;

/** The cells of a planning grid that water must go around. */
final class ClosedCells {
    /** Higher than any ground, so nothing flows onto a closed cell while there is another way. */
    static final float WALL = 5_000f;
    /** Blocks beside closed ground over which the planner sees the ground rise, so that rivers turn away before they reach it. */
    private static final int TURN = 128;
    private static final double RISE = 48D;
    /** Blocks by which the foot of that rise wanders, so that no river follows a straight edge. */
    private static final int WANDER = 40;
    private static final int WANDER_SCALE = 144;
    private static final long SALT_WANDER = 0x4c414e4457414cL;

    private final ClosedGround ground;
    private final BitSet cells = new BitSet();

    ClosedCells(ClosedGround ground, DemGrid grid) {
        this.ground = ground;
        if (ground != ClosedGround.NONE) {
            for (int cell = 0; cell < grid.values().length; cell++) {
                cells.set(cell, ground.contains(grid.blockX(cell), grid.blockZ(cell)));
            }
        }
    }

    BitSet cells() {
        return cells;
    }

    void wallUp(DemGrid grid) {
        cells.stream().forEach(cell -> grid.values()[cell] = WALL);
    }

    /** Lets the open ground above the sea rise towards the closed ground. Only the way of the rivers follows from it, not their height. */
    void raise(DemGrid grid, int seaLevel, long seed) {
        int around = TURN + WANDER;
        int last = grid.values().length - 1;
        if (ground == ClosedGround.NONE || !ground.touches(grid.originX() - around, grid.originZ() - around, grid.blockX(last) + around, grid.blockZ(last) + around)) {
            return;
        }
        int margin = Math.ceilDiv(around, grid.cell());
        int width = grid.width() + 2 * margin;
        float[] away = away(grid, margin);
        float[] heights = grid.values();
        for (int cell = 0; cell < heights.length; cell++) {
            float distance = away[(cell / grid.width() + margin) * width + cell % grid.width() + margin];
            if (heights[cell] > seaLevel && !cells.get(cell) && distance < around) {
                double wander = WANDER * ValueNoise.at(seed, SALT_WANDER, grid.blockX(cell), grid.blockZ(cell), WANDER_SCALE);
                double near = Math.max(0D, 1D - (distance + wander) / TURN);
                heights[cell] += (float) (RISE * near * near);
            }
        }
    }

    /** Blocks from the cells of the grid, and of a margin around it, to the edge of the closed ground. */
    private float[] away(DemGrid grid, int margin) {
        int width = grid.width() + 2 * margin;
        int depth = grid.depth() + 2 * margin;
        float[] away = new float[width * depth];
        for (int cell = 0; cell < away.length; cell++) {
            boolean closed = ground.contains(grid.originX() + (cell % width - margin) * grid.cell(), grid.originZ() + (cell / width - margin) * grid.cell());
            away[cell] = closed ? -grid.cell() / 2f : Float.POSITIVE_INFINITY;
        }
        for (int cell = 0; cell < away.length; cell++) {
            nearer(away, width, cell, 1, grid.cell());
        }
        for (int cell = away.length - 1; cell >= 0; cell--) {
            nearer(away, width, cell, -1, grid.cell());
        }
        return away;
    }

    private static void nearer(float[] away, int width, int cell, int pass, int size) {
        int x = cell % width;
        for (int dx = -1; dx <= 1; dx++) {
            int before = cell - pass * width + dx;
            if (x + dx >= 0 && x + dx < width && before >= 0 && before < away.length) {
                away[cell] = Math.min(away[cell], away[before] + size * (dx == 0 ? 1f : 1.4142135f));
            }
        }
        if (x - pass >= 0 && x - pass < width) {
            away[cell] = Math.min(away[cell], away[cell - pass] + size);
        }
    }

    /** Whether the only way out of a basin leads over closed ground. */
    boolean holds(Basin basin) {
        return cells.get(basin.spillIndex());
    }

    /** Drops the channels whose water would have to cross closed ground. */
    void dropLost(BitSet channels, int[] receivers) {
        if (cells.isEmpty()) {
            return;
        }
        BitSet lost = (BitSet) cells.clone();
        BitSet known = (BitSet) cells.clone();
        int[] way = new int[receivers.length];
        for (int channel = channels.nextSetBit(0); channel >= 0; channel = channels.nextSetBit(channel + 1)) {
            int length = 0;
            int cell = channel;
            while (cell >= 0 && !known.get(cell)) {
                known.set(cell);
                way[length++] = cell;
                cell = receivers[cell];
            }
            if (cell >= 0 && lost.get(cell)) {
                Arrays.stream(way, 0, length).forEach(lost::set);
            }
        }
        channels.andNot(lost);
    }
}
