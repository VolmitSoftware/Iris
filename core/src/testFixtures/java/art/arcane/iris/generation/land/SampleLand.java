package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * A small made-up land for tests that need no server, no pack and no interpreter. It owns the blocks from {@link #FIRST}
 * to {@link #LAST} in X and Z, so the chunks from 0 to 8 hold it and those at the edge are mixed. Iris' own ground stays
 * as it is. From west to east it has:
 * <ul>
 * <li>a plain with its ground at land Y 79 and a pond of 8 x 8 blocks from {@link #POND_X} and {@link #POND_Z}, 3 deep</li>
 * <li>a plateau from {@link #STEP_X} with its ground at 91, a step of 12 blocks</li>
 * <li>low ground from {@link #LOW_X} at 69</li>
 * <li>a sea from {@link #SEA_X} with its bottom at 49 and its highest water at 62, in a biome of its own</li>
 * </ul>
 */
public final class SampleLand implements LandRuntime, LandPlan {
    public static final String DIMENSION = "sample:land";
    public static final int FIRST = 8;
    public static final int LAST = 135;
    public static final int POND_X = 20;
    public static final int POND_Z = 40;
    public static final int STEP_X = 40;
    public static final int LOW_X = 72;
    public static final int SEA_X = 104;
    public static final int BORDER = 96;
    /** The fluidHeight of the Iris dimension that this land fits into, in world Y. */
    public static final int FLUID_HEIGHT = 50;
    /** The first land Y above the sea. */
    public static final int SEA_LEVEL = 63;
    public static final int OFFSET = FLUID_HEIGHT - (SEA_LEVEL - 1);
    public static final int MIN_Y = -64;
    public static final int HEIGHT = 384;
    public static final int PLAINS = 0;
    public static final int OCEAN = 1;

    private static final int WIDTH = 16;
    private static final int POND_SIZE = 8;
    private static final int DRY_DISTANCE = 16;
    private static final long SEED = 1234L;

    private final Land land;
    private final LandBiomes biomes;
    private final LandPalette palette;
    private final LandBend bend;
    private volatile Beards beards;
    private final int bedrock;
    private final int stone;
    private final int dirt;
    private final int grass;
    private final int gravel;
    private final int water;

    /** Land that only the offset moves. */
    public SampleLand() {
        this((blockX, blockZ) -> 0);
    }

    /** @param bend how far the ground of each land column moves up */
    public SampleLand(LandBend bend) {
        this.bend = bend;
        Files files = new Files();
        LandDimension source = LandDimension.of(files, Json.parse("""
                {"type": {"min_y": %d, "height": %d}, "generator": {"type": "minecraft:noise",
                 "biome_source": {"type": "minecraft:checkerboard", "biomes": ["minecraft:plains", "minecraft:ocean"], "scale": 2},
                 "settings": {"noise": {"min_y": %d, "height": %d}, "sea_level": %d, "legacy_random_source": false,
                  "default_fluid": "minecraft:water", "material_rule": {"type": "minecraft:block", "result_state": "minecraft:stone"},
                  "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0,
                   "chunk_surface_level": 0, "final_density": 0}}}}""".formatted(MIN_Y, HEIGHT, MIN_Y, HEIGHT, SEA_LEVEL)), DIMENSION, SEED);
        land = new Land(0, DIMENSION, source, OFFSET);
        biomes = new LandBiomes(Collections.singletonList(LandBiomes.of(source, files)));
        BlockStates states = source.states();
        bedrock = states.id("minecraft:bedrock");
        stone = states.id("minecraft:stone");
        dirt = states.id("minecraft:dirt");
        grass = states.id("minecraft:grass_block");
        gravel = states.id("minecraft:gravel");
        water = states.id("minecraft:water");
        palette = new ServerPalette(DIMENSION, source);
    }

    public Land land() {
        return land;
    }

    /** What the installed {@link Beards} name for a chunk, or null. The ground of this land does not follow it. */
    public LandBeard beard(int chunkX, int chunkZ) {
        return beards == null ? null : beards.of(land, chunkX, chunkZ);
    }

    /** The first free land Y above the ground. */
    public static int floor(int blockX, int blockZ) {
        if (blockX >= SEA_X) {
            return 50;
        }
        if (blockX >= LOW_X) {
            return 70;
        }
        if (blockX >= STEP_X) {
            return 92;
        }
        return isPond(blockX, blockZ) ? 77 : 80;
    }

    /** The first free land Y above the ground or the water. */
    public static int surface(int blockX, int blockZ) {
        return blockX >= SEA_X ? SEA_LEVEL : isPond(blockX, blockZ) ? 80 : floor(blockX, blockZ);
    }

    private static boolean isPond(int blockX, int blockZ) {
        return blockX >= POND_X && blockX < POND_X + POND_SIZE && blockZ >= POND_Z && blockZ < POND_Z + POND_SIZE;
    }

    private static int biomeAt(int blockX) {
        return blockX >= SEA_X ? OCEAN : PLAINS;
    }

    private int blockAt(int blockX, int landY, int blockZ) {
        int floor = floor(blockX, blockZ);
        int surface = surface(blockX, blockZ);
        if (landY < MIN_Y || landY >= surface) {
            return BlockStates.AIR;
        }
        if (landY >= floor) {
            return water;
        }
        if (landY == MIN_Y) {
            return bedrock;
        }
        if (landY == floor - 1) {
            return surface > floor ? gravel : grass;
        }
        return landY >= floor - 4 ? dirt : stone;
    }

    @Override
    public List<Land> lands() {
        return List.of(land);
    }

    @Override
    public LandPlan plan() {
        return this;
    }

    @Override
    public LandBiomes biomes() {
        return biomes;
    }

    @Override
    public LandColumns columns(int chunkX, int chunkZ) {
        Reach reach = reach(chunkX, chunkZ);
        if (reach == Reach.IRIS || reach == Reach.BESIDE) {
            return null;
        }
        LandColumns columns = new LandColumns();
        LandBlocks blocks = chunk(land, chunkX, chunkZ);
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                if (owner(chunkX * WIDTH + x, chunkZ * WIDTH + z) != IRIS) {
                    columns.add(land, blocks, move(chunkX * WIDTH + x, chunkZ * WIDTH + z), x, z, MIN_Y, MIN_Y + HEIGHT + OFFSET);
                }
            }
        }
        return columns;
    }

    @Override
    public LandBlocks chunk(Land land, int chunkX, int chunkZ) {
        return new Blocks(chunkX, chunkZ);
    }

    @Override
    public LandColumn column(Land land, int blockX, int blockZ) {
        int[] blocks = new int[HEIGHT];
        Arrays.fill(blocks, BlockStates.AIR);
        Arrays.fill(blocks, 0, surface(blockX, blockZ) - MIN_Y, water);
        Arrays.fill(blocks, 0, floor(blockX, blockZ) - MIN_Y, LandColumn.ROCK);
        return new LandColumn(MIN_Y, blocks);
    }

    @Override
    public int biome(Land land, int blockX, int landY, int blockZ) {
        return biomeAt(blockX);
    }

    @Override
    public ColumnMove move(int blockX, int blockZ) {
        return new ColumnMove(MIN_Y, floor(blockX, blockZ), shift(blockX, blockZ));
    }

    /** Needs a bound platform. */
    @Override
    public LandPalette palette(Land land) {
        return palette;
    }

    @Override
    public void beards(Beards beards) {
        this.beards = beards;
    }

    @Override
    public void close() {
    }

    @Override
    public int border() {
        return BORDER;
    }

    @Override
    public Reach reach(int chunkX, int chunkZ) {
        int minX = chunkX * WIDTH;
        int minZ = chunkZ * WIDTH;
        int maxX = minX + WIDTH - 1;
        int maxZ = minZ + WIDTH - 1;
        if (minX >= FIRST && minZ >= FIRST && maxX <= LAST && maxZ <= LAST) {
            return Reach.LAND;
        }
        if (touches(minX, minZ, maxX, maxZ)) {
            return Reach.MIXED;
        }
        int nearestX = Math.clamp((FIRST + LAST) / 2, minX, maxX);
        int nearestZ = Math.clamp((FIRST + LAST) / 2, minZ, maxZ);
        return distance(nearestX, nearestZ) == Integer.MAX_VALUE ? Reach.IRIS : Reach.BESIDE;
    }

    @Override
    public int owner(int blockX, int blockZ) {
        return blockX >= FIRST && blockX <= LAST && blockZ >= FIRST && blockZ <= LAST ? land.id() : IRIS;
    }

    @Override
    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        return maxX >= FIRST && minX <= LAST && maxZ >= FIRST && minZ <= LAST;
    }

    @Override
    public int distance(int blockX, int blockZ) {
        int distance;
        if (owner(blockX, blockZ) == IRIS) {
            int outsideX = Math.max(Math.max(FIRST - blockX, blockX - LAST), 0);
            int outsideZ = Math.max(Math.max(FIRST - blockZ, blockZ - LAST), 0);
            distance = (int) Math.round(Math.hypot(outsideX, outsideZ));
        } else {
            distance = 1 + Math.min(Math.min(blockX - FIRST, LAST - blockX), Math.min(blockZ - FIRST, LAST - blockZ));
        }
        return distance <= BORDER ? distance : Integer.MAX_VALUE;
    }

    @Override
    public int shift(int blockX, int blockZ) {
        return owner(blockX, blockZ) == IRIS ? 0 : bend.shift(blockX, blockZ);
    }

    @Override
    public double irisHeight(int blockX, int blockZ, double natural) {
        return natural;
    }

    @Override
    public double waterWeight(int blockX, int blockZ) {
        return owner(blockX, blockZ) != IRIS ? 0D : Math.min((distance(blockX, blockZ) - 1D) / (DRY_DISTANCE - 1D), 1D);
    }

    private final class Blocks implements LandBlocks {
        private final int chunkX;
        private final int chunkZ;

        private Blocks(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override
        public int x() {
            return chunkX;
        }

        @Override
        public int z() {
            return chunkZ;
        }

        @Override
        public int minY() {
            return MIN_Y;
        }

        @Override
        public int height() {
            return HEIGHT;
        }

        @Override
        public int block(int x, int landY, int z) {
            return blockAt(chunkX * WIDTH + x, landY, chunkZ * WIDTH + z);
        }

        @Override
        public int biome(int cellX, int cellY, int cellZ) {
            return biomeAt(chunkX * WIDTH + cellX * 4);
        }

        @Override
        public int surface(int x, int z) {
            return SampleLand.surface(chunkX * WIDTH + x, chunkZ * WIDTH + z);
        }

        @Override
        public int floor(int x, int z) {
            return SampleLand.floor(chunkX * WIDTH + x, chunkZ * WIDTH + z);
        }

        /** One block of the pond, its highest at the lower corner. */
        @Override
        public void updates(UpdateConsumer consumer) {
            if (chunkX == POND_X / WIDTH && chunkZ == POND_Z / WIDTH) {
                consumer.at(POND_X % WIDTH, SampleLand.surface(POND_X, POND_Z) - 1, POND_Z % WIDTH);
            }
        }
    }

    /** What the interpreter reads of a dimension, with the same noise for every id. */
    private static final class Files implements DataFiles {
        private static final Set<String> SOLID = Set.of("minecraft:bedrock", "minecraft:stone", "minecraft:dirt", "minecraft:grass_block",
                "minecraft:gravel");

        @Override
        public DataFile find(String registry, String id) {
            return switch (registry) {
                case "worldgen/biome" -> new DataFile(id, id, Json.parse("{\"temperature\": 0.8, \"carvers\": []}"));
                case "worldgen/noise" -> new DataFile(id, id, Json.parse("{\"base_octave\": -6}"));
                default -> null;
            };
        }

        @Override
        public Set<String> ids(String registry) {
            return Set.of();
        }

        @Override
        public Set<String> tag(String registry, String id) {
            return switch (id) {
                case "minecraft:blocks_motion_in_heightmap" -> SOLID;
                case "minecraft:is_ocean" -> Set.of("minecraft:ocean");
                default -> Set.of();
            };
        }
    }
}
