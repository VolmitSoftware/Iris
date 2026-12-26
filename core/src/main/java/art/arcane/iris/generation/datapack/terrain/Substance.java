package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.noise.Volume;

import java.util.Arrays;

/** What the density functions alone make of a volume: rock, air and fluids. One per thread. */
final class Substance {
    static final int SOLID = Aquifer.SOLID;
    // Heights are looked for from the top down in parts of this many blocks.
    private static final int SLAB = 32;

    private final TerrainFunctions functions;
    private final DensityEvaluator evaluator;
    private final FluidRule fluids;
    private final Aquifer aquifer;
    private Volume volume;
    private int[] blocks = new int[0];
    private boolean[] flowing = new boolean[0];
    private int[] tops = new int[0];
    private int highest;

    /** @param aquifer null when the dimension has none */
    Substance(TerrainFunctions functions, DensityEvaluator evaluator, FluidRule fluids, Aquifer aquifer) {
        this.functions = functions;
        this.evaluator = evaluator;
        this.fluids = fluids;
        this.aquifer = aquifer;
    }

    void fill(Volume space) {
        volume = space;
        int size = space.size();
        if (blocks.length < size) {
            blocks = new int[size];
            flowing = new boolean[size];
        }
        if (tops.length < space.sizeX() * space.sizeZ()) {
            tops = new int[space.sizeX() * space.sizeZ()];
        }
        Arrays.fill(flowing, 0, size, false);
        if (aquifer != null) {
            aquifer.start(space);
        }
        float[] density = evaluator.take(size);
        evaluator.fill(functions.finalDensity(), density, space);
        highest = -1;
        for (int z = 0; z < space.sizeZ(); z++) {
            for (int x = 0; x < space.sizeX(); x++) {
                int top = fillColumn(density, x, z);
                tops[x + z * space.sizeX()] = top;
                highest = Math.max(highest, top);
            }
        }
        evaluator.give(density);
    }

    /**
     * Finds the first free heights of columns without their blocks, over all blocks and over the rock.
     *
     * @param columns a grid that is as high as the land
     */
    void heights(Volume columns, int[] surfaces, int[] floors) {
        int count = columns.sizeX() * columns.sizeZ();
        Arrays.fill(surfaces, 0, count, columns.minY());
        Arrays.fill(floors, 0, count, columns.minY());
        if (aquifer != null) {
            aquifer.start(columns);
        }
        int step = evaluator.dependsOnExtent() ? columns.sizeY() : SLAB;
        float[] density = evaluator.take(count * Math.min(step, columns.sizeY()));
        int open = count;
        for (int top = columns.sizeY(); top > 0 && open > 0; top -= step) {
            int from = Math.max(top - step, 0);
            Volume slab = new Volume(columns.sizeX(), top - from, columns.sizeZ(), columns.minX(), columns.minY() + from, columns.minZ(),
                    columns.stepX(), 1, columns.stepZ());
            evaluator.fill(functions.finalDensity(), density, slab);
            for (int column = 0; column < count; column++) {
                if (floors[column] == columns.minY() && descend(density, slab, column, columns.minY(), surfaces, floors)) {
                    open--;
                }
            }
        }
        evaluator.give(density);
    }

    /** Whether the column reaches rock in this slab. */
    private boolean descend(float[] density, Volume slab, int column, int minY, int[] surfaces, int[] floors) {
        int blockX = slab.blockX(column / slab.sizeZ());
        int blockZ = slab.blockZ(column % slab.sizeZ());
        int bottom = column * slab.sizeY();
        for (int y = slab.sizeY() - 1; y >= 0; y--) {
            int blockY = slab.blockY(y);
            float value = density[bottom + y];
            int block = value > 0F ? SOLID : at(blockX, blockY, blockZ, value);
            if (block != BlockStates.AIR && surfaces[column] == minY) {
                surfaces[column] = blockY + 1;
            }
            if (block == SOLID) {
                floors[column] = blockY + 1;
                return true;
            }
        }
        return false;
    }

    private int fillColumn(float[] density, int x, int z) {
        int blockX = volume.blockX(x);
        int blockZ = volume.blockZ(z);
        int bottom = volume.index(x, 0, z);
        int top = -1;
        for (int y = volume.sizeY() - 1; y >= 0; y--) {
            int blockY = volume.blockY(y);
            float value = density[bottom + y];
            int block;
            if (value > 0F) {
                block = SOLID;
            } else {
                block = at(blockX, blockY, blockZ, value);
                if (block != BlockStates.AIR && block != SOLID) {
                    flowing[bottom + y] = isFlowing();
                }
            }
            blocks[bottom + y] = block;
            if (top < 0 && block != BlockStates.AIR) {
                top = y;
            }
        }
        return top;
    }

    /** What a block of this density is: {@link #SOLID}, air or a fluid. */
    int at(int blockX, int blockY, int blockZ, double density) {
        if (aquifer != null) {
            return aquifer.block(blockX, blockY, blockZ, density);
        }
        return density > 0D ? SOLID : FluidRule.blockAt(fluids.at(blockY), blockY);
    }

    /** Whether the fluid that {@link #at} gave last has to flow once the chunk is there. */
    boolean isFlowing() {
        return aquifer != null && aquifer.isFlowing();
    }

    Volume volume() {
        return volume;
    }

    int block(int index) {
        return blocks[index];
    }

    void setSolid(int index) {
        blocks[index] = SOLID;
    }

    boolean flows(int index) {
        return flowing[index];
    }

    /** The index of the highest block of a column that is not air, or -1. */
    int top(int x, int z) {
        return tops[x + z * volume.sizeX()];
    }

    /** The index of the highest block of all columns that is not air, or -1. */
    int highest() {
        return highest;
    }

    int gradientX(int x, int z) {
        return top(Math.min(x + 1, volume.sizeX() - 1), z) - top(Math.max(x - 1, 0), z);
    }

    int gradientZ(int x, int z) {
        return top(x, Math.min(z + 1, volume.sizeZ() - 1)) - top(x, Math.max(z - 1, 0));
    }
}
