package art.arcane.iris.probe;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.probe.RealPackProbeSupport.EngineSession;
import art.arcane.iris.probe.RealPackProbeSupport.GeneratedChunk;
import art.arcane.iris.probe.RealPackProbeSupport.Workspace;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Chunks of the sample pack from the real engine, decorated by the stages that a server runs. Heights are world Y. */
final class LandWorld implements AutoCloseable {
    /** Iris' own country beside the overworld of the packs. */
    static final String MEETING = "meeting";
    /** The same country alone. */
    static final String ALONE = "alone";

    /** The same country with the overworld and the Nether. */
    static final String SEVERAL = "several";

    private static final int WIDTH = 16;
    private static final int CELL = 4;
    private static final TagKey<Block> SOLID = TagKey.create(Registries.BLOCK, Identifier.parse("minecraft:blocks_motion_in_heightmap"));

    private final Map<String, BlockState> states = new ConcurrentHashMap<>();
    private final Map<Long, Column[]> bare = new HashMap<>();
    private final Map<Long, ProtoChunk> chunks = new HashMap<>();
    private final Map<Long, Integer> hashes = new HashMap<>();
    private final LandGame game;
    private final long seed;
    private final Workspace workspace;
    private final EngineSession session;
    private final Engine engine;
    private final LandWorldStages stages;

    LandWorld(LandGame game, String dimension, long seed) throws Exception {
        this(game, Path.of(Objects.requireNonNull(LandWorld.class.getResource("/land-world")).toURI()), dimension, seed);
    }

    LandWorld(LandGame game, Path pack, String dimension, long seed) throws Exception {
        this.game = game;
        this.seed = seed;
        workspace = RealPackProbeSupport.openWorkspace(pack.toFile(), dimension, "[land]");
        LandSource source = wanted -> game.files();
        IrisServices.register(EnginePlatformHooks.class, new EnginePlatformHooks() {
            @Override
            public LandSource landSource(Engine asking) {
                return source;
            }
        });
        session = workspace.openPreview(seed);
        engine = session.engine();
        stages = new LandWorldStages(this, chunks);
    }

    LandGame game() {
        return game;
    }

    long seed() {
        return seed;
    }

    Engine engine() {
        return engine;
    }

    LandWorldStages stages() {
        return stages;
    }

    /** Null in a world without land. */
    LandRuntime land() {
        return engine.getComplex().getLand();
    }

    int bottom() {
        return engine.getMinHeight();
    }

    int height() {
        return engine.getHeight();
    }

    boolean isLand(int blockX, int blockZ) {
        return owner(blockX, blockZ) != LandPlan.IRIS;
    }

    /** The id of the land of a column, or {@link LandPlan#IRIS}. */
    int owner(int blockX, int blockZ) {
        return land() == null ? LandPlan.IRIS : land().plan().owner(blockX, blockZ);
    }

    /** What the engine makes, not kept. */
    GeneratedChunk generate(int chunkX, int chunkZ) {
        return RealPackProbeSupport.generateChunk(engine, chunkX, chunkZ);
    }

    /** Makes the bare chunks of a square and one around it. */
    void make(Area area) {
        for (int x = area.chunkX() - 1; x <= area.chunkX() + area.side(); x++) {
            for (int z = area.chunkZ() - 1; z <= area.chunkZ() + area.side(); z++) {
                chunk(x, z);
            }
        }
    }

    /** Makes a square and places structures and features in it, as a server does it chunk by chunk. */
    void decorate(Area area) {
        make(area);
        for (int x = area.chunkX(); x < area.chunkX() + area.side(); x++) {
            for (int z = area.chunkZ(); z < area.chunkZ() + area.side(); z++) {
                stages.decorate(x, z);
            }
        }
    }

    ProtoChunk chunk(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        ProtoChunk chunk = chunks.get(key);
        if (chunk == null) {
            GeneratedChunk made = generate(chunkX, chunkZ);
            chunk = convert(made);
            hashes.put(key, hash(made));
            chunks.put(key, chunk);
            bare.put(key, columns(chunk));
        }
        return chunk;
    }

    /** Of the bare chunk. */
    int hash(int chunkX, int chunkZ) {
        chunk(chunkX, chunkZ);
        return hashes.get(ChunkPos.pack(chunkX, chunkZ));
    }

    static int hash(GeneratedChunk chunk) {
        int hash = 0;
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                for (int y = 0; y < chunk.height(); y++) {
                    NativeBlockState state = chunk.blocks().getRaw(x, y, z);
                    NativeBiome biome = chunk.biomes().getRaw(x, y, z);
                    hash = 31 * hash + (state == null || state.isAir() ? 0 : state.key().hashCode()) + 7 * (biome == null ? 0 : biome.key().hashCode());
                }
            }
        }
        return hash;
    }

    /** Frees all chunks made so far. */
    void forget() {
        chunks.clear();
        bare.clear();
        hashes.clear();
    }

    BlockState block(int blockX, int y, int blockZ) {
        ProtoChunk chunk = chunk(blockX >> 4, blockZ >> 4);
        return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(blockX & 15, y & 15, blockZ & 15);
    }

    /** A column as the engine alone made it. */
    Column bare(int blockX, int blockZ) {
        chunk(blockX >> 4, blockZ >> 4);
        return bare.get(ChunkPos.pack(blockX >> 4, blockZ >> 4))[(blockX & 15) * WIDTH + (blockZ & 15)];
    }

    /** The highest block that something can stand on, as it is now. */
    int ground(int blockX, int blockZ) {
        int y = Math.min(bare(blockX, blockZ).ground() + 40, bottom() + height() - 1);
        while (y > bottom() && !isGround(block(blockX, y, blockZ))) {
            y--;
        }
        return y;
    }

    BlockState state(NativeBlockState state) {
        return state == null || state.isAir() ? LandWorldStages.AIR : states.computeIfAbsent(state.key(), LandWorld::parse);
    }

    private static BlockState parse(String key) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, key, false).blockState();
        } catch (CommandSyntaxException unknown) {
            throw new IllegalArgumentException("The game has no " + key, unknown);
        }
    }

    /** Whether a block is neither air, fluid or plant nor a part of the objects and the hut of the sample pack. */
    static boolean isGround(BlockState state) {
        return state.is(SOLID) && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.PLANKS)
                && !state.is(BlockTags.STAIRS) && !state.is(BlockTags.SLABS) && !state.is(BlockTags.DOORS)
                && !state.is(BlockTags.FENCES) && !state.is(Blocks.MOSSY_COBBLESTONE);
    }

    private ProtoChunk convert(GeneratedChunk made) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(made.chunkX(), made.chunkZ()), UpgradeData.EMPTY,
                LevelHeightAccessor.create(bottom(), height()), PalettedContainerFactory.create(game.registries()), null);
        Registry<Biome> biomes = game.registries().lookupOrThrow(Registries.BIOME);
        Map<String, Holder<Biome>> known = new HashMap<>();
        for (int y = 0; y < made.height(); y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < WIDTH; z++) {
                    BlockState state = state(made.blocks().getRaw(x, y, z));
                    if (!state.isAir()) {
                        chunk.getSection(y >> 4).setBlockState(x, y & 15, z, state, false);
                    }
                    NativeBiome biome = (x | y | z) % CELL == 0 ? made.biomes().getRaw(x, y, z) : null;
                    if (biome != null) {
                        Holder<Biome> holder = known.computeIfAbsent(biome.key(), key -> biomes.get(Identifier.parse(key)).orElseThrow());
                        chunk.getSection(y >> 4).setBiome(x, y & 15, z, holder);
                    }
                }
            }
        }
        return LandFeatureWorld.ready(chunk);
    }

    private Column[] columns(ProtoChunk chunk) {
        Column[] columns = new Column[WIDTH * WIDTH];
        for (int column = 0; column < columns.length; column++) {
            int x = column / WIDTH;
            int z = column % WIDTH;
            int ground = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            int water = Integer.MIN_VALUE;
            while (ground > bottom() && !isGround(chunk.getSection(chunk.getSectionIndex(ground)).getBlockState(x, ground & 15, z))) {
                if (water == Integer.MIN_VALUE && !chunk.getSection(chunk.getSectionIndex(ground)).getBlockState(x, ground & 15, z).getFluidState().isEmpty()) {
                    water = ground;
                }
                ground--;
            }
            columns[column] = new Column(ground, Math.max(ground, water));
        }
        return columns;
    }

    @Override
    public void close() throws Exception {
        try (Workspace ignored = workspace; EngineSession closing = session; LandWorldStages placing = stages) {
            forget();
        }
    }

    /** A square of chunks. */
    record Area(int chunkX, int chunkZ, int side) {
        static Area around(int blockX, int blockZ, int side) {
            return new Area((blockX >> 4) - side / 2, (blockZ >> 4) - side / 2, side);
        }

        int minX() {
            return chunkX * WIDTH;
        }

        int minZ() {
            return chunkZ * WIDTH;
        }

        int width() {
            return side * WIDTH;
        }
    }

    /**
     * @param ground the highest block that something can stand on
     * @param water  the highest fluid above it, or the ground
     */
    record Column(int ground, int water) {
        boolean isWet() {
            return water > ground;
        }
    }
}
