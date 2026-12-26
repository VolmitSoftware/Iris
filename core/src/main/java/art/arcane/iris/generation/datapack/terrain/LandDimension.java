package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.BiomeSource;
import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.carve.Carvers;
import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityProgram;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.material.MaterialCompiler;
import art.arcane.iris.generation.datapack.material.MaterialEvaluator;
import art.arcane.iris.generation.datapack.material.MaterialProgram;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.List;

/**
 * A dimension of a stack of datapacks for one seed, ready to give land. The same files and seed give the same land on
 * every platform and every version of the game. Any number of threads may share it, each with its own {@link #generator}.
 */
public final class LandDimension {
    /** The preset of a normal world, which holds the dimensions that no file defines. */
    public static final String NORMAL = "minecraft:normal";
    private static final String DIMENSIONS = "dimension";
    private static final String PRESETS = "worldgen/world_preset";
    private static final String TYPES = "dimension_type";
    /** Written by Iris when it reads the land of a server whose mods place biomes in code. */
    private static final String PLACEMENTS = "iris/biome_placement";
    private static final String NOISE_GENERATOR = "minecraft:noise";

    final long seed;
    final int minY;
    final int height;
    final Heights land;
    final NoiseSettings settings;
    final TerrainFunctions functions;
    final DensityProgram program;
    final PositionalRandom aquifers;
    final BiomeSource source;
    final BlockStates states;
    final FluidRule fluids;
    final int lava;
    final MaterialEvaluator.Shared materials;
    final SurfaceExtensions extensions;
    final Carvers carvers;

    private LandDimension(DataFiles files, Json dimension, DataFile placement, String origin, long seed) {
        this.seed = seed;
        Json generator = dimension.need("generator");
        String type = DataFiles.fullId(generator.need("type").asString());
        if (!type.equals(NOISE_GENERATOR)) {
            throw new IllegalArgumentException("its land comes from the generator " + type + ", and only " + NOISE_GENERATOR + " can be read");
        }
        Json space = space(files, dimension.need("type"));
        minY = space.need("min_y").asInt();
        height = space.need("height").asInt();
        settings = NoiseSettings.read(files, generator.need("settings"), origin);
        int bottom = Math.max(minY, settings.minY());
        land = new Heights(bottom, Math.max(Math.min(minY + height, settings.minY() + settings.height()) - bottom, 0), settings.seaLevel());
        source = BiomeSource.read(files, generator.need("biome_source"), placement, seed);
        WorldNoise noise = new WorldNoise(files, seed, settings.legacyRandom());
        aquifers = noise.random("minecraft:aquifer");
        states = new BlockStates(files);
        lava = states.id("minecraft:lava");
        fluids = new FluidRule(settings.seaLevel(), states.id(settings.defaultFluid()), lava);
        Heights anchors = settings.anchors(minY, height);
        DensityCompiler densities = new DensityCompiler(files, noise, anchors);
        functions = TerrainFunctions.compile(settings, densities);
        MaterialProgram rules = compileRules(files, noise, anchors, densities);
        program = densities.finish();
        materials = MaterialEvaluator.Shared.of(rules, source.biomes(), noise, states, settings.seaLevel(), functions.surfaceLevel());
        extensions = new SurfaceExtensions(noise, states, settings.seaLevel());
        carvers = Carvers.read(files, source.biomes(), anchors, seed);
    }

    private static Json space(DataFiles files, Json type) {
        if (type.isString()) {
            DataFile file = files.get(TYPES, DataFiles.fullId(type.asString()));
            try {
                return space(files, file.json());
            } catch (IllegalArgumentException error) {
                throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
            }
        }
        NoiseSettings.check(type.need("min_y").asInt(), type.need("height").asInt());
        return type;
    }

    private MaterialProgram compileRules(DataFiles files, WorldNoise noise, Heights anchors, DensityCompiler densities) {
        try {
            return new MaterialCompiler(files, noise, anchors, densities, states, source.biomes()).compile(settings.materialRule());
        } catch (IllegalArgumentException error) {
            throw new DatapackException(settings.origin() + ": " + error.getMessage(), error);
        }
    }

    /**
     * Loads a dimension as a world of the game has it: its own file, or else the entry of a world preset.
     *
     * @param preset such as {@link #NORMAL} or {@code minecraft:amplified}
     */
    public static LandDimension load(DataFiles files, String dimension, String preset, long seed) {
        String id = DataFiles.fullId(dimension);
        DataFile file = files.find(DIMENSIONS, id);
        if (file != null) {
            return of(files, file.json(), files.find(PLACEMENTS, id), file.origin(), seed);
        }
        DataFile presets = files.get(PRESETS, DataFiles.fullId(preset));
        Json entry = presets.json().need("dimensions").get(id);
        if (entry == null) {
            throw new DatapackException("Neither a file nor the preset " + preset + " has the dimension " + id);
        }
        return of(files, entry, files.find(PLACEMENTS, id), presets.origin(), seed);
    }

    /** @param origin the file that messages about the dimension name */
    public static LandDimension of(DataFiles files, Json dimension, String origin, long seed) {
        return of(files, dimension, null, origin, seed);
    }

    private static LandDimension of(DataFiles files, Json dimension, DataFile placement, String origin, long seed) {
        try {
            return new LandDimension(files, dimension, placement, origin, seed);
        } catch (IllegalArgumentException error) {
            throw new DatapackException(origin + ": " + error.getMessage(), error);
        }
    }

    /** One for each thread. */
    public LandGenerator generator() {
        return new LandGenerator(this);
    }

    public BlockStates states() {
        return states;
    }

    /** In the order of the game, which places features by it. A checkerboard can name a biome twice. */
    public List<LandBiome> biomes() {
        return source.biomes();
    }

    public int minY() {
        return minY;
    }

    public int height() {
        return height;
    }

    /** The bottom of what the generator fills. The Nether of the game has 256 blocks and fills 128 of them. */
    public int groundMinY() {
        return settings.minY();
    }

    public int groundHeight() {
        return settings.height();
    }

    /** The first height above the sea. */
    public int seaLevel() {
        return settings.seaLevel();
    }

    /** Whether the hollows of the land fill with a fluid up to {@link #seaLevel}. */
    public boolean hasSea() {
        return !states.isAir(states.id(settings.defaultFluid())) && settings.seaLevel() > land.minY();
    }
}
