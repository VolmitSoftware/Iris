package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.BiomeCells;
import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.carve.CarvingMask;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.material.MaterialEvaluator;
import art.arcane.iris.generation.datapack.noise.Volume;

import java.util.Arrays;

/** Makes the land of a {@link LandDimension} chunk by chunk, in any order. One per thread. */
public final class LandGenerator {
    private static final int WIDTH = 16;
    // Carvers look at the biomes of 17 x 17 chunks, and chunks next to each other at nearly the same.
    private static final int KNOWN_BIOMES = 32;
    private static final int NO_CEILING = -2032 << 4;
    // Two arrays of block numbers and one of flags, beside the buffers of the evaluator.
    private static final int BLOCK_BYTES = 9;

    private final LandDimension dimension;
    private final DensityEvaluator evaluator;
    private final BiomeCells biomes;
    private final Substance rock;
    private final MaterialEvaluator materials;
    private final CarvingMask mask;
    private final LandChunk chunk;
    private final LandColumn column;
    private final LandBiome[] biomeTable;
    private final long[] knownChunks = new long[KNOWN_BIOMES * KNOWN_BIOMES];
    private final byte[] isKnown = new byte[KNOWN_BIOMES * KNOWN_BIOMES];
    private final int[] knownBiomes = new int[KNOWN_BIOMES * KNOWN_BIOMES];

    LandGenerator(LandDimension dimension) {
        this.dimension = dimension;
        evaluator = new DensityEvaluator(dimension.program, true);
        biomes = new BiomeCells(dimension.source, dimension.functions.climate(), evaluator, dimension.seed, dimension.minY, dimension.height);
        Aquifer.Steps aquifers = dimension.functions.aquifers();
        rock = new Substance(dimension.functions, evaluator, dimension.fluids, aquifers == null ? null
                : new Aquifer(aquifers, evaluator, dimension.aquifers, dimension.fluids, dimension.states, dimension.lava));
        materials = new MaterialEvaluator(dimension.materials, evaluator, biomes);
        mask = dimension.carvers.mask();
        chunk = new LandChunk(dimension.states, biomes, dimension.minY, dimension.height);
        column = new LandColumn(dimension.land.minY());
        biomeTable = dimension.biomes().toArray(new LandBiome[0]);
    }

    /** About how much memory it keeps for the next chunk. */
    public long bytes() {
        return evaluator.bytes() + (long) BLOCK_BYTES * WIDTH * WIDTH * dimension.height;
    }

    /** The land of a chunk. It is valid until the next call. */
    public LandChunk chunk(int chunkX, int chunkZ) {
        return chunk(chunkX, chunkZ, null);
    }

    /**
     * The land of a chunk with its ground shaped around structures. It is valid until the next call.
     *
     * @param beard null where no structure is near
     */
    public LandChunk chunk(int chunkX, int chunkZ, LandBeard beard) {
        chunk.clear(chunkX, chunkZ);
        evaluator.clear();
        biomes.fill(chunkX, chunkZ);
        int height = dimension.land.height();
        if (height == 0) {
            return chunk;
        }
        boolean carved = carve(chunkX, chunkZ);
        evaluator.clear();
        evaluator.beard(beard == null ? null : new StructureGround(beard, chunkX, chunkZ));
        rock.fill(Volume.blocks(WIDTH, height, WIDTH, chunkX * WIDTH, dimension.land.minY(), chunkZ * WIDTH));
        materials.start(Volume.blocks(WIDTH, Math.max(rock.highest() + 1, 1), WIDTH, chunkX * WIDTH, dimension.land.minY(), chunkZ * WIDTH));
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                finish(x, z, carved);
            }
        }
        materials.finish();
        evaluator.beard(null);
        return chunk;
    }

    /**
     * One column before surface rules and carvers, as the game shows it to structures. It is valid until the next call.
     * For heights alone {@link #heights} is faster.
     */
    public LandColumn column(int blockX, int blockZ) {
        evaluator.clear();
        int height = dimension.land.height();
        if (height > 0) {
            rock.fill(Volume.blocks(1, height, 1, blockX, dimension.land.minY(), blockZ));
        }
        column.read(rock, height);
        return column;
    }

    /**
     * The surface and the floor of a square of columns, before surface rules and carvers. Both arrays lie by Z, then X,
     * and hold the first free heights, or the bottom of the land where a column is empty.
     *
     * @param step how many blocks the columns lie apart
     * @param size how many columns there are along each side
     */
    public void heights(int blockX, int blockZ, int step, int size, int[] surface, int[] floor) {
        evaluator.clear();
        int height = dimension.land.height();
        if (height == 0) {
            Arrays.fill(surface, 0, size * size, dimension.land.minY());
            Arrays.fill(floor, 0, size * size, dimension.land.minY());
            return;
        }
        rock.heights(new Volume(size, height, size, blockX, dimension.land.minY(), blockZ, step, 1, step), surface, floor);
    }

    /** The biome of the cell of 4 blocks that holds this block, as a number of {@link LandDimension#biomes}. */
    public int biome(int blockX, int landY, int blockZ) {
        evaluator.clear();
        return biomes.at(blockX >> 2, landY >> 2, blockZ >> 2);
    }

    private boolean carve(int chunkX, int chunkZ) {
        if (dimension.carvers.isEmpty()) {
            return false;
        }
        evaluator.clear();
        dimension.carvers.carve(chunkX, chunkZ, this::carverBiome, mask);
        return !mask.isEmpty();
    }

    private int carverBiome(int chunkX, int chunkZ) {
        int place = (chunkX & KNOWN_BIOMES - 1) * KNOWN_BIOMES + (chunkZ & KNOWN_BIOMES - 1);
        long key = (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
        if (isKnown[place] == 0 || knownChunks[place] != key) {
            isKnown[place] = 1;
            knownChunks[place] = key;
            knownBiomes[place] = biomes.at(chunkX << 2, 0, chunkZ << 2);
        }
        return knownBiomes[place];
    }

    private void finish(int x, int z, boolean carved) {
        Volume volume = rock.volume();
        int blockX = volume.blockX(x);
        int blockZ = volume.blockZ(z);
        int top = rock.top(x, z);
        int height = volume.minY() + top + 1;
        LandBiome biome = biomeTable[biomes.block(blockX, height, blockZ)];
        if (SurfaceExtensions.hasPillars(biome)) {
            top = dimension.extensions.raisePillar(rock, x, z);
        }
        materials.column(blockX, blockZ, rock.gradientX(x, z), rock.gradientZ(x, z));
        fill(x, z, top, carved);
        if (SurfaceExtensions.hasIcebergs(biome)) {
            dimension.extensions.addIceberg(new Column(x, z, carved), biome, blockX, blockZ, height, materials.lowestSurface());
        }
    }

    private void fill(int x, int z, int top, boolean hasCaves) {
        Volume volume = rock.volume();
        BlockStates states = dimension.states;
        int blockX = volume.blockX(x);
        int blockZ = volume.blockZ(z);
        int bottom = volume.index(x, 0, z);
        int above = 0;
        int water = MaterialEvaluator.NO_WATER;
        int ceiling = Integer.MAX_VALUE;
        boolean openedTop = false;
        for (int y = top; y >= 0; y--) {
            int blockY = volume.blockY(y);
            int block = rock.block(bottom + y);
            boolean carved = hasCaves && mask.isCarved(x, blockY, z);
            if (block != Substance.SOLID) {
                openedTop &= carved;
                if (block == BlockStates.AIR) {
                    above = 0;
                    water = MaterialEvaluator.NO_WATER;
                    continue;
                }
                if (water == MaterialEvaluator.NO_WATER) {
                    water = blockY + 1;
                }
                place(x, blockY, z, block, rock.flows(bottom + y));
                continue;
            }
            if (y <= ceiling) {
                ceiling = ceiling(bottom, y);
            }
            above++;
            int below = y - ceiling + 1;
            block = materials.block(blockY, above, below, water);
            if (carved && (block == MaterialEvaluator.NONE || !states.isUncarvable(block))) {
                int fluid = rock.at(blockX, blockY, blockZ, 0D);
                if (fluid != Substance.SOLID) {
                    openedTop |= above == 1;
                    if (fluid != BlockStates.AIR) {
                        place(x, blockY, z, fluid, rock.isFlowing());
                    }
                    continue;
                }
            }
            if (openedTop) {
                openedTop = false;
                if (block != MaterialEvaluator.NONE && states.isDirt(block)) {
                    block = materials.block(blockY, 1, below, water);
                }
            }
            if (block != MaterialEvaluator.NONE) {
                place(x, blockY, z, block, states.isWet(block));
            }
        }
    }

    private int ceiling(int bottom, int y) {
        for (int below = y - 1; below >= 0; below--) {
            if (rock.block(bottom + below) != Substance.SOLID) {
                return below + 1;
            }
        }
        return NO_CEILING;
    }

    private void place(int x, int blockY, int z, int block, boolean flows) {
        chunk.set(x, blockY, z, block);
        if (flows) {
            chunk.update(x, blockY, z);
        }
    }

    private final class Column implements SurfaceExtensions.Column {
        private final int x;
        private final int z;
        private final boolean hasCaves;

        private Column(int x, int z, boolean hasCaves) {
            this.x = x;
            this.z = z;
            this.hasCaves = hasCaves;
        }

        @Override
        public int block(int blockY) {
            return chunk.block(x, blockY, z);
        }

        @Override
        public void set(int blockY, int block) {
            if (blockY >= dimension.minY && blockY < dimension.minY + dimension.height && !(hasCaves && mask.isCarved(x, blockY, z))) {
                place(x, blockY, z, block, false);
            }
        }
    }
}
