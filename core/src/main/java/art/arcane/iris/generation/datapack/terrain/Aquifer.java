package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.noise.Volume;
import art.arcane.iris.generation.datapack.random.GameRandom;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.Arrays;

/** Decides for each hollow block whether it is air, a fluid of its own level, or a wall between two of them. One per thread. */
final class Aquifer {
    /** The rock of the terrain, which surface rules turn into blocks. */
    static final int SOLID = -1;
    private static final int WAY_BELOW = -2032 << 4;
    private static final int GRID_HEIGHT = 12;
    private static final double FLOWING = similarity(100, 144);
    private static final int[] SURFACE_CHUNKS_X = {0, -2, -1, 0, 1, -3, -2, -1, 1, -2, -1, 0, 1};
    private static final int[] SURFACE_CHUNKS_Z = {0, -1, -1, -1, -1, 0, 0, 0, 0, 1, 1, 1, 1};
    private static final long UNKNOWN = Long.MIN_VALUE;
    private static final int NO_HEIGHT = Integer.MIN_VALUE;

    /** The steps of the functions that aquifers have in noise settings. */
    record Steps(int barrier, int floodedness, int spread, int lava, int exclusion, int surface) {
    }

    private final Steps steps;
    private final DensityEvaluator evaluator;
    private final PositionalRandom random;
    private final FluidRule fluids;
    private final BlockStates blocks;
    private final int lavaBlock;
    private int minGridX;
    private int minGridY;
    private int minGridZ;
    private int gridSizeX;
    private int gridSizeZ;
    private int skipAbove;
    private long[] statuses = new long[0];
    private int[] centers = new int[0];
    private int[] surfaces = new int[0];
    private int surfaceMinX;
    private int surfaceMinZ;
    private int surfaceSizeX;
    private int surfaceSizeZ;
    private double barrier;
    private boolean flowing;

    Aquifer(Steps steps, DensityEvaluator evaluator, PositionalRandom random, FluidRule fluids, BlockStates blocks, int lavaBlock) {
        this.steps = steps;
        this.evaluator = evaluator;
        this.random = random;
        this.fluids = fluids;
        this.blocks = blocks;
        this.lavaBlock = lavaBlock;
    }

    /** Has to be called before the blocks of {@code volume} are asked for. */
    void start(Volume volume) {
        minGridX = volume.minX() - 5 >> 4;
        minGridY = Math.floorDiv(volume.minY() + 1, GRID_HEIGHT) - 1;
        minGridZ = volume.minZ() - 5 >> 4;
        int maxGridX = (volume.maxX() - 5 >> 4) + 1;
        int maxGridY = Math.floorDiv(volume.maxY() + 1, GRID_HEIGHT) + 1;
        int maxGridZ = (volume.maxZ() - 5 >> 4) + 1;
        gridSizeX = maxGridX - minGridX + 1;
        gridSizeZ = maxGridZ - minGridZ + 1;
        int size = gridSizeX * (maxGridY - minGridY + 1) * gridSizeZ;
        if (statuses.length < size) {
            statuses = new long[size];
            centers = new int[size * 3];
        }
        Arrays.fill(statuses, 0, size, UNKNOWN);
        Arrays.fill(centers, 0, size * 3, NO_HEIGHT);
        int highest = adjusted(sampleSurfaces(minGridX << 4, minGridZ << 4, (maxGridX << 4) + 9, (maxGridZ << 4) + 9));
        skipAbove = (Math.floorDiv(highest + GRID_HEIGHT, GRID_HEIGHT) + 1) * GRID_HEIGHT + 11 - 1;
    }

    /** Whether the fluid of the last block has to flow once the chunk is there. */
    boolean isFlowing() {
        return flowing;
    }

    int block(int blockX, int blockY, int blockZ, double density) {
        flowing = false;
        if (density > 0D) {
            return SOLID;
        }
        long global = fluids.at(blockY);
        int globalBlock = FluidRule.blockAt(global, blockY);
        if (blockY > skipAbove) {
            return globalBlock;
        }
        if (blocks.isLava(globalBlock)) {
            return lavaBlock;
        }
        int gridX = blockX - 5 >> 4;
        int gridY = Math.floorDiv(blockY + 1, GRID_HEIGHT);
        int gridZ = blockZ - 5 >> 4;
        int distance1 = Integer.MAX_VALUE;
        int distance2 = Integer.MAX_VALUE;
        int distance3 = Integer.MAX_VALUE;
        int distance4 = Integer.MAX_VALUE;
        int index1 = 0;
        int index2 = 0;
        int index3 = 0;
        int index4 = 0;
        for (int x = gridX; x <= gridX + 1; x++) {
            for (int y = gridY - 1; y <= gridY + 1; y++) {
                for (int z = gridZ; z <= gridZ + 1; z++) {
                    int index = ((y - minGridY) * gridSizeZ + z - minGridZ) * gridSizeX + x - minGridX;
                    int distance = distance(index, x, y, z, blockX, blockY, blockZ);
                    if (distance1 >= distance) {
                        index4 = index3;
                        index3 = index2;
                        index2 = index1;
                        index1 = index;
                        distance4 = distance3;
                        distance3 = distance2;
                        distance2 = distance1;
                        distance1 = distance;
                    } else if (distance2 >= distance) {
                        index4 = index3;
                        index3 = index2;
                        index2 = index;
                        distance4 = distance3;
                        distance3 = distance2;
                        distance2 = distance;
                    } else if (distance3 >= distance) {
                        index4 = index3;
                        index3 = index;
                        distance4 = distance3;
                        distance3 = distance;
                    } else if (distance4 >= distance) {
                        index4 = index;
                        distance4 = distance;
                    }
                }
            }
        }
        long status1 = status(index1);
        double similarity12 = similarity(distance1, distance2);
        int block = FluidRule.blockAt(status1, blockY);
        if (similarity12 <= 0D) {
            flowing = similarity12 >= FLOWING && status1 != status(index2);
            return block;
        }
        if (blocks.isWater(block) && blocks.isLava(FluidRule.blockAt(fluids.at(blockY - 1), blockY - 1))) {
            flowing = true;
            return block;
        }
        barrier = Double.NaN;
        long status2 = status(index2);
        if (density + similarity12 * pressure(blockX, blockY, blockZ, status1, status2) > 0D) {
            return SOLID;
        }
        long status3 = status(index3);
        double similarity13 = similarity(distance1, distance3);
        if (similarity13 > 0D && density + similarity12 * similarity13 * pressure(blockX, blockY, blockZ, status1, status3) > 0D) {
            return SOLID;
        }
        double similarity23 = similarity(distance2, distance3);
        if (similarity23 > 0D && density + similarity12 * similarity23 * pressure(blockX, blockY, blockZ, status2, status3) > 0D) {
            return SOLID;
        }
        flowing = status1 != status2 || similarity23 >= FLOWING && status2 != status3 || similarity13 >= FLOWING && status1 != status3
                || similarity13 >= FLOWING && similarity(distance1, distance4) >= FLOWING && status1 != status(index4);
        return block;
    }

    private int distance(int index, int gridX, int gridY, int gridZ, int blockX, int blockY, int blockZ) {
        int center = index * 3;
        if (centers[center] == NO_HEIGHT) {
            GameRandom source = random.at(gridX, gridY, gridZ);
            centers[center] = (gridX << 4) + source.nextInt(10);
            // The game keeps 12 bits of the height.
            centers[center + 1] = gridY * GRID_HEIGHT + source.nextInt(9) << 20 >> 20;
            centers[center + 2] = (gridZ << 4) + source.nextInt(10);
        }
        int x = centers[center] - blockX;
        int y = centers[center + 1] - blockY;
        int z = centers[center + 2] - blockZ;
        return x * x + y * y + z * z;
    }

    private static double similarity(int distance1, int distance2) {
        return 1D - (distance2 - distance1) / 25D;
    }

    private double pressure(int blockX, int blockY, int blockZ, long status1, long status2) {
        int block1 = FluidRule.blockAt(status1, blockY);
        int block2 = FluidRule.blockAt(status2, blockY);
        if (blocks.isLava(block1) && blocks.isWater(block2) || blocks.isWater(block1) && blocks.isLava(block2)) {
            return 2D;
        }
        int level1 = FluidRule.level(status1);
        int level2 = FluidRule.level(status2);
        int difference = Math.abs(level1 - level2);
        if (difference == 0) {
            return 0D;
        }
        double above = blockY + 0.5D - 0.5D * (level1 + level2);
        double inside = difference / 2D - Math.abs(above);
        double gradient;
        if (above > 0D) {
            gradient = inside > 0D ? inside / 1.5D : inside / 2.5D;
        } else {
            double shifted = 3D + inside;
            gradient = shifted > 0D ? shifted / 3D : shifted / 10D;
        }
        double noise = 0D;
        if (gradient >= -2D && gradient <= 2D) {
            if (Double.isNaN(barrier)) {
                barrier = evaluator.value(steps.barrier(), blockX, blockY, blockZ);
            }
            noise = barrier;
        }
        return 2D * (noise + gradient);
    }

    private long status(int index) {
        long status = statuses[index];
        if (status == UNKNOWN) {
            status = findStatus(centers[index * 3], centers[index * 3 + 1], centers[index * 3 + 2]);
            statuses[index] = status;
        }
        return status;
    }

    private long findStatus(int x, int y, int z) {
        long global = fluids.at(y);
        int lowest = Integer.MAX_VALUE;
        int top = y + GRID_HEIGHT;
        boolean underSea = false;
        for (int i = 0; i < SURFACE_CHUNKS_X.length; i++) {
            int surface = surface(x + (SURFACE_CHUNKS_X[i] << 4), z + (SURFACE_CHUNKS_Z[i] << 4));
            int adjusted = adjusted(surface);
            if (i == 0 && y - GRID_HEIGHT > adjusted) {
                return global;
            }
            boolean opens = top > adjusted;
            if (opens || i == 0) {
                long fluid = fluids.at(adjusted);
                if (!blocks.isAir(FluidRule.blockAt(fluid, adjusted))) {
                    if (i == 0) {
                        underSea = true;
                    }
                    if (opens) {
                        return fluid;
                    }
                }
            }
            lowest = Math.min(lowest, surface);
        }
        int level = findLevel(x, y, z, FluidRule.level(global), lowest, underSea);
        return FluidRule.fluid(level, findBlock(x, y, z, FluidRule.block(global), level));
    }

    private static int adjusted(int surface) {
        return surface + 8;
    }

    private int findLevel(int x, int y, int z, int globalLevel, int lowestSurface, boolean underSea) {
        if (evaluator.value(steps.exclusion(), x, y, z) > 0D) {
            return WAY_BELOW;
        }
        int depth = adjusted(lowestSurface) - y;
        double factor = underSea ? clampedMap(depth, 0D, 64D, 1D, 0D) : 0D;
        double floodedness = Math.clamp((double) evaluator.value(steps.floodedness(), x, y, z), -1D, 1D);
        if (floodedness - map(factor, 1D, 0D, -0.3D, 0.8D) > 0D) {
            return globalLevel;
        }
        if (floodedness - map(factor, 1D, 0D, -0.8D, 0.4D) > 0D) {
            int cellY = Math.floorDiv(y, 40);
            double spread = evaluator.value(steps.spread(), Math.floorDiv(x, 16), cellY, Math.floorDiv(z, 16)) * 10F;
            return Math.min(lowestSurface, cellY * 40 + 20 + (int) Math.floor(spread / 3) * 3);
        }
        return WAY_BELOW;
    }

    private int findBlock(int x, int y, int z, int globalBlock, int level) {
        if (level <= -10 && level != WAY_BELOW && globalBlock != lavaBlock
                && Math.abs((double) evaluator.value(steps.lava(), Math.floorDiv(x, 64), Math.floorDiv(y, 40), Math.floorDiv(z, 64))) > 0.3D) {
            return lavaBlock;
        }
        return globalBlock;
    }

    private static double map(double value, double fromMin, double fromMax, double toMin, double toMax) {
        return toMin + (value - fromMin) / (fromMax - fromMin) * (toMax - toMin);
    }

    private static double clampedMap(double value, double fromMin, double fromMax, double toMin, double toMax) {
        double factor = (value - fromMin) / (fromMax - fromMin);
        return factor < 0D ? toMin : factor > 1D ? toMax : toMin + factor * (toMax - toMin);
    }

    private int surface(int blockX, int blockZ) {
        int x = blockX >> 2;
        int z = blockZ >> 2;
        int index = (x - surfaceMinX) * surfaceSizeZ + z - surfaceMinZ;
        if (surfaces[index] == NO_HEIGHT) {
            surfaces[index] = (int) Math.floor(evaluator.value(steps.surface(), x << 2, 0, z << 2));
        }
        return surfaces[index];
    }

    private int sampleSurfaces(int minX, int minZ, int maxX, int maxZ) {
        surfaceMinX = minX - 48 >> 2;
        surfaceMinZ = minZ - 16 >> 2;
        surfaceSizeX = (maxX + 16 >> 2) - surfaceMinX + 1;
        surfaceSizeZ = (maxZ + 16 >> 2) - surfaceMinZ + 1;
        int size = surfaceSizeX * surfaceSizeZ;
        if (surfaces.length < size) {
            surfaces = new int[size];
        }
        Arrays.fill(surfaces, 0, size, NO_HEIGHT);
        int quartX = minX >> 2;
        int quartZ = minZ >> 2;
        Volume volume = new Volume((maxX >> 2) - quartX + 1, 1, (maxZ >> 2) - quartZ + 1, quartX << 2, 0, quartZ << 2, 4, 1, 4);
        float[] values = evaluator.take(volume.size());
        evaluator.fill(steps.surface(), values, volume);
        int highest = Integer.MIN_VALUE;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                int surface = (int) Math.floor(values[volume.index(x, 0, z)]);
                surfaces[(quartX + x - surfaceMinX) * surfaceSizeZ + quartZ + z - surfaceMinZ] = surface;
                highest = Math.max(highest, surface);
            }
        }
        evaluator.give(values);
        return highest;
    }
}
