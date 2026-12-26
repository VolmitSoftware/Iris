package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.density.DensityNode;
import art.arcane.iris.generation.datapack.noise.Volume;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.Digests;

import java.util.Arrays;
import java.util.List;

/** The biomes of one chunk: per cell of 4 blocks, and per block with the jagged borders that the game draws between cells. One per thread. */
public final class BiomeCells {
    static final int CLIMATES = 6;
    // A chunk and the cells around it, which decide about its outer blocks.
    private static final int WIDTH = 6;

    /**
     * The steps of the climate functions, in the order in which biomes list them.
     *
     * @param erosionHasHeight whether the erosion can change with the height
     */
    public record Climate(int[] steps, boolean erosionHasHeight) {
        private static final int EROSION = 3;
        private static final List<String> NAMES = List.of("temperature", "vegetation", "continents", "erosion", "depth", "ridges");

        /** @param router the noise_router of the noise settings */
        public static Climate compile(Json router, DensityCompiler compiler) {
            int[] steps = new int[CLIMATES];
            boolean erosionHasHeight = false;
            for (int i = 0; i < CLIMATES; i++) {
                DensityNode node = compiler.parse(router.need(NAMES.get(i)));
                steps[i] = compiler.compile(node);
                erosionHasHeight |= i == EROSION && DensityCompiler.hasHeight(node);
            }
            return new Climate(steps, erosionHasHeight);
        }
    }

    private final BiomeSource source;
    private final Climate steps;
    private final DensityEvaluator evaluator;
    private final long zoomSeed;
    private final int minQuartY;
    private final int height;
    private final int[] cells;
    private final ClimateLookup lookup;
    private final long[] climate = new long[ClimatePoint.DIMENSIONS];
    // Each chunk around this one by its place, when the biomes of its cells had to be found in its own order.
    private final int[][] neighbours = new int[9][];
    private final boolean separate;
    private int minQuartX;
    private int minQuartZ;

    /** @param minY the lowest block of the world, which may lie below its land */
    public BiomeCells(BiomeSource source, Climate steps, DensityEvaluator evaluator, long seed, int minY, int worldHeight) {
        this.source = source;
        this.steps = steps;
        this.evaluator = evaluator;
        zoomSeed = zoomSeed(seed);
        minQuartY = minY >> 2;
        height = worldHeight >> 2;
        cells = new int[WIDTH * WIDTH * height];
        lookup = source.kind == BiomeSource.Kind.MULTI_NOISE ? new ClimateLookup(source.climates) : null;
        separate = evaluator.dependsOnExtent();
    }

    private static long zoomSeed(long seed) {
        byte[] bytes = new byte[8];
        for (int i = 0; i < 8; i++) {
            bytes[i] = (byte) (seed >>> i * 8);
        }
        byte[] digest = Digests.sha256(bytes);
        long result = 0L;
        for (int i = 7; i >= 0; i--) {
            result = result << 8 | digest[i] & 255L;
        }
        return result;
    }

    public void fill(int chunkX, int chunkZ) {
        minQuartX = (chunkX << 2) - 1;
        minQuartZ = (chunkZ << 2) - 1;
        if (source.kind == BiomeSource.Kind.MULTI_NOISE) {
            fillClimates();
            return;
        }
        if (source.kind == BiomeSource.Kind.THE_END) {
            fillEnd();
            return;
        }
        int index = 0;
        for (int x = minQuartX; x < minQuartX + WIDTH; x++) {
            for (int z = minQuartZ; z < minQuartZ + WIDTH; z++) {
                Arrays.fill(cells, index, index + height, source.patterned(x, z));
                index += height;
            }
        }
    }

    private void fillEnd() {
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                int from = (x * WIDTH + z) * height;
                int quartX = minQuartX + x;
                int quartZ = minQuartZ + z;
                if (source.end != null) {
                    fillModdedEnd(from, quartX, quartZ);
                    continue;
                }
                // The four cells of a chunk that lie in a row have the same biome.
                if (z > 1 && z < WIDTH - 1) {
                    System.arraycopy(cells, from - height, cells, from, height);
                } else if (x > 1 && x < WIDTH - 1) {
                    System.arraycopy(cells, from - WIDTH * height, cells, from, height);
                } else if (BiomeSource.isCentralEnd(quartX, quartZ)) {
                    Arrays.fill(cells, from, from + height, 0);
                } else if (steps.erosionHasHeight) {
                    for (int y = 0; y < height; y++) {
                        cells[from + y] = outerEnd(quartX, minQuartY + y, quartZ);
                    }
                } else {
                    Arrays.fill(cells, from, from + height, outerEnd(quartX, 0, quartZ));
                }
            }
        }
    }

    private void fillModdedEnd(int from, int quartX, int quartZ) {
        if (!steps.erosionHasHeight) {
            Arrays.fill(cells, from, from + height, end(quartX, 0, quartZ));
            return;
        }
        for (int y = 0; y < height; y++) {
            cells[from + y] = end(quartX, minQuartY + y, quartZ);
        }
    }

    private int end(int quartX, int quartY, int quartZ) {
        int plain = BiomeSource.isCentralEnd(quartX, quartZ) ? 0
                : source.end == null || !source.end.isByCell() ? outerEnd(quartX, quartY, quartZ)
                : BiomeSource.end(evaluator.value(steps.steps[Climate.EROSION], quartX << 2, quartY << 2, quartZ << 2));
        return source.end == null ? plain : source.end.biome(plain, quartX, quartZ);
    }

    private int outerEnd(int quartX, int quartY, int quartZ) {
        return BiomeSource.end(evaluator.value(steps.steps[Climate.EROSION], (quartX >> 2 << 4) + 8, quartY << 2, (quartZ >> 2 << 4) + 8));
    }

    private Volume volume(int fromX, int fromZ, int width) {
        return new Volume(width, height, width, fromX << 2, minQuartY << 2, fromZ << 2, 4, 4, 4);
    }

    private float[][] sample(Volume volume) {
        float[][] climates = new float[CLIMATES][];
        for (int i = 0; i < CLIMATES; i++) {
            climates[i] = evaluator.take(volume.size());
            evaluator.fill(steps.steps[i], climates[i], volume);
        }
        return climates;
    }

    /** The region of each column of a square, or null without regions. */
    private int[] regions(int fromX, int fromZ, int width) {
        return source.regions == null ? null : source.regions.fill(fromX, fromZ, width);
    }

    private void release(float[][] climates) {
        for (int i = CLIMATES - 1; i >= 0; i--) {
            evaluator.give(climates[i]);
        }
    }

    private void aim(float[][] climates, int index) {
        for (int i = 0; i < CLIMATES; i++) {
            climate[i] = (long) (climates[i][index] * 10000F);
        }
    }

    private void fillClimates() {
        Arrays.fill(neighbours, null);
        Volume volume = volume(minQuartX, minQuartZ, WIDTH);
        if (separate) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < WIDTH; z++) {
                    for (int y = 0; y < height; y++) {
                        cells[volume.index(x, y, z)] = inOrderOfItsChunk(x, y, z);
                    }
                }
            }
            return;
        }
        float[][] climates = sample(volume);
        int[] regions = regions(minQuartX, minQuartZ, WIDTH);
        fillInOrder(volume, climates, 1, regions, cells);
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                if (x > 0 && x < WIDTH - 1 && z > 0 && z < WIDTH - 1) {
                    continue;
                }
                int region = regions == null ? 0 : regions[x * WIDTH + z];
                lookup.forget();
                for (int y = 0; y < height; y++) {
                    int index = volume.index(x, y, z);
                    aim(climates, index);
                    int biome = lookup.biome(region, climate);
                    cells[index] = lookup.isTied(region, climate) ? inOrderOfItsChunk(x, y, z) : biome;
                }
            }
        }
        release(climates);
    }

    /** Fills a chunk in the order of the game, since of two equally near biomes it keeps the one it found last. */
    private void fillInOrder(Volume volume, float[][] climates, int from, int[] regions, int[] out) {
        lookup.forget();
        for (int section = 0; section < height; section += 4) {
            for (int x = from; x < from + 4; x++) {
                for (int y = section; y < section + 4; y++) {
                    for (int z = from; z < from + 4; z++) {
                        int index = volume.index(x, y, z);
                        aim(climates, index);
                        out[index] = lookup.biome(regions == null ? 0 : regions[x * volume.sizeX() + z], climate);
                    }
                }
            }
        }
    }

    private int inOrderOfItsChunk(int x, int y, int z) {
        int quartX = minQuartX + x;
        int quartZ = minQuartZ + z;
        int place = (x + 3 >> 2) * 3 + (z + 3 >> 2);
        int[] biomes = neighbours[place];
        if (biomes == null) {
            Volume volume = volume(quartX & ~3, quartZ & ~3, 4);
            float[][] climates = sample(volume);
            biomes = new int[volume.size()];
            fillInOrder(volume, climates, 0, regions(quartX & ~3, quartZ & ~3, 4), biomes);
            release(climates);
            neighbours[place] = biomes;
        }
        return biomes[y + ((quartZ & 3) + (quartX & 3) * 4) * height];
    }

    /** The biome of any one cell. */
    public int at(int quartX, int quartY, int quartZ) {
        return switch (source.kind) {
            case FIXED, CHECKERBOARD -> source.patterned(quartX, quartZ);
            case THE_END -> end(quartX, quartY, quartZ);
            case MULTI_NOISE -> {
                for (int i = 0; i < CLIMATES; i++) {
                    climate[i] = (long) (evaluator.value(steps.steps[i], quartX << 2, quartY << 2, quartZ << 2) * 10000F);
                }
                lookup.forget();
                yield lookup.biome(source.region(quartX, quartZ), climate);
            }
        };
    }

    /** The biome of a cell of the chunk, counted from its lowest corner. */
    public int cell(int x, int y, int z) {
        return cells[y + ((x + 1) * WIDTH + z + 1) * height];
    }

    public int height() {
        return height;
    }

    /** The biome of a block of the chunk. Below and above the world it is that of its last block. */
    public int block(int blockX, int anyY, int blockZ) {
        int blockY = Math.clamp(anyY, minQuartY << 2, (minQuartY + height << 2) - 1);
        int x = (blockX - 2 >> 2) - minQuartX;
        int y = (blockY - 2 >> 2) - minQuartY;
        int z = (blockZ - 2 >> 2) - minQuartZ;
        int lowY = Math.clamp(y, 0, height - 1);
        int highY = Math.clamp(y + 1, 0, height - 1);
        int column = (x * WIDTH + z) * height;
        int c000 = cells[column + lowY];
        int c010 = cells[column + highY];
        int c001 = cells[column + height + lowY];
        int c011 = cells[column + height + highY];
        int c100 = cells[column + WIDTH * height + lowY];
        int c110 = cells[column + WIDTH * height + highY];
        int c101 = cells[column + (WIDTH + 1) * height + lowY];
        int c111 = cells[column + (WIDTH + 1) * height + highY];
        if (c000 == c001 && c000 == c010 && c000 == c011 && c000 == c100 && c000 == c101 && c000 == c110 && c000 == c111) {
            return c000;
        }
        double insideX = (blockX - 2 & 3) / 4D;
        double insideY = (blockY - 2 & 3) / 4D;
        double insideZ = (blockZ - 2 & 3) / 4D;
        int nearest = 0;
        double shortest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            int upX = i >> 2;
            int upY = i >> 1 & 1;
            int upZ = i & 1;
            double distance = distance(minQuartX + x + upX, minQuartY + y + upY, minQuartZ + z + upZ, insideX - upX, insideY - upY, insideZ - upZ);
            if (shortest > distance) {
                shortest = distance;
                nearest = i;
            }
        }
        return switch (nearest) {
            case 0 -> c000;
            case 1 -> c001;
            case 2 -> c010;
            case 3 -> c011;
            case 4 -> c100;
            case 5 -> c101;
            case 6 -> c110;
            default -> c111;
        };
    }

    private double distance(int quartX, int quartY, int quartZ, double x, double y, double z) {
        long mixed = zoomSeed;
        mixed = next(mixed, quartX);
        mixed = next(mixed, quartY);
        mixed = next(mixed, quartZ);
        mixed = next(mixed, quartX);
        mixed = next(mixed, quartY);
        mixed = next(mixed, quartZ);
        double shiftedX = x + shift(mixed);
        mixed = next(mixed, zoomSeed);
        double shiftedY = y + shift(mixed);
        mixed = next(mixed, zoomSeed);
        double shiftedZ = z + shift(mixed);
        return shiftedX * shiftedX + shiftedY * shiftedY + shiftedZ * shiftedZ;
    }

    static long next(long value, long added) {
        return value * (value * 6364136223846793005L + 1442695040888963407L) + added;
    }

    private static double shift(long mixed) {
        return ((mixed >> 24 & 1023L) - 512L) * (0.9D / 1024D);
    }
}
