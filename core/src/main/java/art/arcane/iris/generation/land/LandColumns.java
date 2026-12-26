package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandMover;

import java.util.Arrays;

/** The final ground of one chunk in world Y. Columns of Iris answer {@link LandPlan#IRIS} as owner and nothing else. */
public final class LandColumns {
    private static final int WIDTH = 16;
    private static final int COLUMNS = WIDTH * WIDTH;

    // All arrays lie by X, then Z.
    private final int[] owners = new int[COLUMNS];
    private final int[] grounds = new int[COLUMNS];
    private final int[] fluids = new int[COLUMNS];
    private final int[] tops = new int[COLUMNS];
    private final int[] biomes = new int[COLUMNS];

    LandColumns() {
        Arrays.fill(owners, LandPlan.IRIS);
    }

    /**
     * Takes over a column of a finished chunk.
     *
     * @param bottom the lowest Y of the world
     * @param top    the first Y above the world, which cuts off what reaches higher
     */
    void add(Land land, LandBlocks blocks, ColumnMove move, int x, int z, int bottom, int top) {
        int column = x * WIDTH + z;
        BlockStates states = land.source().states();
        int highest = top - 1 - land.offset();
        int floor = move.floor();
        int rock = move.ground() - 1;
        if (rock > highest) {
            rock = highest;
            while (rock >= blocks.minY() && !states.blocksMotion(LandMover.shown(blocks, states, move, x, rock, z))) {
                rock--;
            }
            floor = move.source(rock) + 1;
        }
        int ground = floor > blocks.minY() ? Math.max(rock + land.offset(), bottom - 1) : bottom - 1;
        int surface = LandMover.surface(blocks, states, move, x, z);
        if (surface - 1 > highest) {
            surface = highest + 1;
            while (surface > blocks.minY() && LandMover.shown(blocks, states, move, x, surface - 1, z) == BlockStates.AIR) {
                surface--;
            }
        }
        int fluid = Math.min(blocks.surface(x, z) - 1, highest);
        while (fluid >= floor && !states.isWet(blocks.block(x, fluid, z))) {
            fluid--;
        }
        owners[column] = land.id();
        grounds[column] = ground;
        // Fluids keep their height when the ground under them moves.
        fluids[column] = fluid < floor ? ground : Math.max(fluid + land.offset(), ground);
        tops[column] = surface > blocks.minY() ? Math.max(surface - 1 + land.offset(), ground) : ground;
        biomes[column] = blocks.biome(x >> 2, Math.max(floor - 1 - blocks.minY(), 0) >> 2, z >> 2);
    }

    /** {@link Land#id} or {@link LandPlan#IRIS}. All places are from 0 to 15. */
    public int owner(int x, int z) {
        return owners[x * WIDTH + z];
    }

    /** The Y of the highest solid block, or one below the world where a column has none. */
    public int ground(int x, int z) {
        return land(grounds, x, z);
    }

    /** The Y of the highest fluid that stands on the ground, or of the ground where it is dry. */
    public int fluid(int x, int z) {
        return land(fluids, x, z);
    }

    /** The Y of the highest block, which can be water. */
    public int top(int x, int z) {
        return land(tops, x, z);
    }

    /** The biome at the ground as a number of the land's {@code biomes()}. */
    public int biome(int x, int z) {
        return land(biomes, x, z);
    }

    private int land(int[] values, int x, int z) {
        int column = x * WIDTH + z;
        if (owners[column] == LandPlan.IRIS) {
            throw new IllegalStateException("Column " + x + ", " + z + " belongs to Iris");
        }
        return values[column];
    }
}
