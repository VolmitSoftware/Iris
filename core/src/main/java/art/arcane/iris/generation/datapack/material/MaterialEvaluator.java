package art.arcane.iris.generation.datapack.material;

import art.arcane.iris.generation.datapack.biome.BiomeCells;
import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.Volume;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.random.GameRandom;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.List;

/** Runs a {@link MaterialProgram} for the blocks of one chunk, column by column from the top. One per thread. */
public final class MaterialEvaluator {
    /** No rule gave a block. */
    public static final int NONE = -1;
    /** The height of water over a block that has none. */
    public static final int NO_WATER = Integer.MIN_VALUE;
    private static final int SURFACE_ABOVE_LEVEL = 8;
    private static final int UNKNOWN = Integer.MIN_VALUE;

    /** The parts of a dimension that all threads share. */
    public record Shared(MaterialProgram program, List<LandBiome> biomes, PositionalRandom random, NormalNoise surface, NormalNoise secondary,
                         ClayBands bands, int seaLevel, int surfaceLevelStep) {
        public static Shared of(MaterialProgram program, List<LandBiome> biomes, WorldNoise noise, BlockStates blocks, int seaLevel,
                                int surfaceLevelStep) {
            return new Shared(program, biomes, noise.random(), noise.noise(FixedNames.SURFACE), noise.noise(FixedNames.SURFACE_SECONDARY),
                    new ClayBands(noise, blocks), seaLevel, surfaceLevelStep);
        }
    }

    private final MaterialProgram program;
    private final LandBiome[] biomes;
    private final int seaLevel;
    private final int surfaceLevelStep;
    private final ClayBands bands;
    private final PositionalRandom random;
    private final NormalNoise surface;
    private final NormalNoise secondary;
    private final DensityEvaluator densities;
    private final BiomeCells cells;
    private final float[][] prefilled;
    private final double[] noiseValues;
    private final int[] noiseColumns;

    private Volume volume;
    private Volume flat;
    private float[] surfaceLevels;
    private int column;
    private int x;
    private int z;
    private int gradientX;
    private int gradientZ;
    private int surfaceDepth;
    private double secondaryValue;
    private boolean hasSecondary;
    private int lowestSurface;
    private boolean hasLowestSurface;
    private int bandShift;
    private boolean hasBandShift;
    private int y;
    private int above;
    private int below;
    private int water;
    private int biome;

    public MaterialEvaluator(Shared shared, DensityEvaluator densities, BiomeCells cells) {
        program = shared.program;
        biomes = shared.biomes.toArray(new LandBiome[0]);
        seaLevel = shared.seaLevel;
        surfaceLevelStep = shared.surfaceLevelStep;
        bands = shared.bands;
        random = shared.random;
        surface = shared.surface;
        secondary = shared.secondary;
        this.densities = densities;
        this.cells = cells;
        prefilled = new float[program.prefilled.length][];
        noiseValues = new double[program.noises.length];
        noiseColumns = new int[program.noises.length];
    }

    /** Begins a chunk. The volume reaches up to its highest block. */
    public void start(Volume blocks) {
        volume = blocks;
        flat = new Volume(blocks.sizeX(), 1, blocks.sizeZ(), blocks.minX(), 0, blocks.minZ(), blocks.stepX(), 1, blocks.stepZ());
        for (int i = 0; i < prefilled.length; i++) {
            MaterialProgram.Prefilled function = program.prefilled[i];
            Volume space = function.hasHeight() ? volume : flat;
            prefilled[i] = densities.take(space.size());
            densities.fill(function.step(), prefilled[i], space);
        }
    }

    public void finish() {
        if (surfaceLevels != null) {
            densities.give(surfaceLevels);
            surfaceLevels = null;
        }
        for (int i = prefilled.length - 1; i >= 0; i--) {
            densities.give(prefilled[i]);
            prefilled[i] = null;
        }
    }

    public void column(int blockX, int blockZ, int surfaceGradientX, int surfaceGradientZ) {
        column++;
        x = blockX;
        z = blockZ;
        gradientX = surfaceGradientX;
        gradientZ = surfaceGradientZ;
        double noise = surface.get(blockX, 0D, blockZ);
        surfaceDepth = (int) (noise * 2.75D + 3D + random.firstDouble(blockX, 0, blockZ) * 0.25D);
        hasSecondary = false;
        hasLowestSurface = false;
        hasBandShift = false;
    }

    /**
     * The block that the rules give, or {@link #NONE}.
     *
     * @param stoneAbove how many blocks of rock lie over this one, itself counted
     * @param stoneBelow the same downwards
     * @param waterTop the height over the highest fluid block above, or {@link #NO_WATER}
     */
    public int block(int blockY, int stoneAbove, int stoneBelow, int waterTop) {
        y = blockY;
        above = stoneAbove;
        below = stoneBelow;
        water = waterTop;
        biome = UNKNOWN;
        MaterialProgram p = program;
        int step = p.start;
        while (true) {
            switch (p.codes[step]) {
                case MaterialProgram.NOTHING -> {
                    return NONE;
                }
                case MaterialProgram.BLOCK -> {
                    return p.first[step];
                }
                case MaterialProgram.BANDS -> {
                    return band();
                }
                case MaterialProgram.VEIN -> {
                    int block = vein(p.veins[p.first[step]], p.randoms[p.second[step]]);
                    if (block != NONE) {
                        return block;
                    }
                    step = p.no[step];
                }
                default -> step = test(step) ? p.yes[step] : p.no[step];
            }
        }
    }

    private boolean test(int step) {
        MaterialProgram p = program;
        return switch (p.codes[step]) {
            case MaterialProgram.BIOME -> p.biomes[p.first[step]][biome()];
            case MaterialProgram.NOISE -> {
                double value = noise(p.first[step]);
                yield value >= p.low[step] && value <= p.high[step];
            }
            case MaterialProgram.NOISE_IN_SPACE -> {
                double value = p.noises[p.first[step]].get(x, y, z);
                yield value >= p.low[step] && value <= p.high[step];
            }
            case MaterialProgram.GRADIENT -> gradient(p.first[step], p.second[step], p.randoms[p.third[step]]);
            case MaterialProgram.ABOVE_HEIGHT -> y + p.third[step] * above >= p.first[step] + surfaceDepth * p.second[step];
            case MaterialProgram.ABOVE_WATER ->
                    water == NO_WATER || y + p.third[step] * above >= water + p.first[step] + surfaceDepth * p.second[step];
            case MaterialProgram.SNOWY -> biomes[biome()].snows(x, y, z, seaLevel);
            case MaterialProgram.STEEP -> gradientX <= -4 || gradientZ >= 4;
            case MaterialProgram.HOLE -> surfaceDepth <= 0;
            case MaterialProgram.ABOVE_SURFACE_LEVEL -> y >= lowestSurface();
            case MaterialProgram.NEAR_FLOOR -> isNear(step, above);
            case MaterialProgram.NEAR_CEILING -> isNear(step, below);
            default -> throw new IllegalStateException("Unknown step " + p.codes[step]);
        };
    }

    private boolean isNear(int step, int depth) {
        int range = program.third[step];
        int more = range == 0 ? 0 : (int) ((secondary() + 1D) / 2D * range);
        return depth <= 1 + program.first[step] + program.second[step] * surfaceDepth + more;
    }

    private boolean gradient(int sureBelow, int neverAbove, PositionalRandom source) {
        if (y <= sureBelow) {
            return true;
        }
        if (y >= neverAbove) {
            return false;
        }
        double part = ((double) y - sureBelow) / ((double) neverAbove - sureBelow);
        return source.firstFloat(x, y, z) < 1D + part * -1D;
    }

    private int biome() {
        if (biome == UNKNOWN) {
            biome = cells.block(x, y, z);
        }
        return biome;
    }

    private double noise(int index) {
        if (noiseColumns[index] != column) {
            noiseColumns[index] = column;
            noiseValues[index] = program.noises[index].get(x, 0D, z);
        }
        return noiseValues[index];
    }

    private double secondary() {
        if (!hasSecondary) {
            hasSecondary = true;
            secondaryValue = secondary.get(x, 0D, z);
        }
        return secondaryValue;
    }

    /** The lowest block that counts as surface in this column. */
    public int lowestSurface() {
        if (!hasLowestSurface) {
            hasLowestSurface = true;
            if (surfaceLevels == null) {
                surfaceLevels = densities.take(flat.size());
                densities.fill(surfaceLevelStep, surfaceLevels, flat);
            }
            lowestSurface = (int) Math.floor(surfaceLevels[flat.indexOfBlock(x, 0, z)]) + surfaceDepth - SURFACE_ABOVE_LEVEL;
        }
        return lowestSurface;
    }

    private int band() {
        if (!hasBandShift) {
            hasBandShift = true;
            bandShift = bands.shift(x, z);
        }
        return bands.block(y, bandShift);
    }

    private int vein(MaterialProgram.Vein vein, PositionalRandom source) {
        float density = prefilled(vein.density());
        if (density <= 0F) {
            return NONE;
        }
        GameRandom chances = source.at(x, y, z);
        if (chances.nextFloat() > density) {
            return NONE;
        }
        float richness = prefilled(vein.richness());
        if (chances.nextFloat() < richness && densities.value(vein.fillerGap(), x, y, z) < 0F) {
            return chances.nextFloat() < vein.rawOreChance() ? vein.rawOre() : vein.ore();
        }
        return vein.filler();
    }

    private float prefilled(int index) {
        MaterialProgram.Prefilled function = program.prefilled[index];
        int place = function.hasHeight() ? volume.indexOfBlock(x, y, z) : flat.indexOfBlock(x, 0, z);
        return place >= 0 ? prefilled[index][place] : densities.value(function.step(), x, y, z);
    }
}
