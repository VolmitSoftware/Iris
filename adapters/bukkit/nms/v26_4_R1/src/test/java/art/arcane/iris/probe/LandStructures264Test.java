package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.nativegen.IrisLandPolicy;
import art.arcane.volmlib.nativelib.terrain.structure.StructureReferencePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.StructureTerrainSettings;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWater;
import art.arcane.volmlib.nativelib.minecraft26_2.land.NativeLandStarts;
import art.arcane.volmlib.nativelib.minecraft26_2.land.NativeLandStructures;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeGenerationHooks;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeLandStage;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructurePostProcessor;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureReferenceRepair;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureTemplateOccupancy;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureVanillaLocator;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureVerticalPlacer;
import io.papermc.paper.configuration.WorldConfiguration;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.dynamic.loading.ClassReloadingStrategy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.IglooPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentMatchers;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The structures of Minecraft's own overworld in land of Iris against those of a normal world with the same seed. */
public final class LandStructures264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();
    @ClassRule
    public static final TemporaryFolder temporary = new TemporaryFolder();

    private static final String OVERWORLD = "minecraft:overworld";
    private static final long SEED = 8_675_309L;
    private static final int OFFSET = -12;
    private static final int EVERYWHERE = 30_000_000;
    private static final int STARTS = 2;
    private static final int CELLS = 7;
    private static final int GROUND_CHUNKS = 24;
    private static final NativeStructureSurfaceFitter.SurfaceStrata.Column SOIL = new NativeStructureSurfaceFitter.SurfaceStrata.Column() {
        @Override
        public BlockState block(int y) {
            return Blocks.STONE.defaultBlockState();
        }

        @Override
        public int soilDepth() {
            return 4;
        }
    };

    private static ClassReloadingStrategy hooks;
    private static LandGame game;
    private static MultiPackResourceManager resources;
    private static LevelStorageSource.LevelStorageAccess storage;
    private static StructureTemplateManager templates;
    private static ChunkGenerator generator;
    private static ChunkGeneratorStructureState state;
    private static ServerLevel level;
    private static LandDimension source;
    private static DimensionType type;
    private static Map<String, List<StructureStart>> normal;

    @BeforeClass
    public static void open() throws IOException {
        hooks = ClassReloadingStrategy.of(ByteBuddyAgent.install());
        NativeGenerationHooks.keepMonumentHeights(new ByteBuddy(), hooks);
        game = LandGame.of(Map.of());
        resources = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(ServerPacksSource.createVanillaPackSource().fullResources()));
        storage = LevelStorageSource.createDefault(temporary.newFolder().toPath()).createAccess("templates");
        templates = new StructureTemplateManager(resources, storage, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK);
        LevelStem overworld = LandGameTerrain.stem(registries(), OVERWORLD, LandDimension.NORMAL);
        generator = overworld.generator();
        type = overworld.type().value();
        source = LandDimension.load(game.files(), OVERWORLD, LandDimension.NORMAL, SEED);
        Path spigot = temporary.newFile("spigot.yml").toPath();
        Files.writeString(spigot, "config-version: 13\nworld-settings:\n  default:\n    verbose: false\n");
        level = stub(ServerLevel.class);
        MinecraftServer server = stub(MinecraftServer.class);
        ServerChunkCache chunks = stub(ServerChunkCache.class);
        StructureManager structures = stub(StructureManager.class);
        WorldConfiguration paper = HeadlessStructureConfiguration.load(new HeadlessStructureConfiguration.Options(
                spigot, "world", Level.OVERWORLD, registries().lookupOrThrow(Registries.STRUCTURE_SET)));
        when(level.registryAccess()).thenReturn(registries());
        when(level.paperConfig()).thenReturn(paper);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(chunks);
        when(level.structureManager()).thenReturn(structures);
        when(server.getStructureTemplateManager()).thenReturn(templates);
        when(server.getWorldGenSettings()).thenReturn(new WorldGenSettings(new WorldOptions(SEED, true, false), new WorldDimensions(Map.of(LevelStem.OVERWORLD, overworld))));
        when(structures.shouldGenerateStructures()).thenReturn(true);
        RandomState random = RandomState.createForGenerator(registries().lookupOrThrow(Registries.NOISE), SEED, generator, heights());
        state = generator.createState(registries().lookupOrThrow(Registries.STRUCTURE_SET), random, SEED, paper);
        state.ensureStructuresGenerated();
        when(chunks.getGeneratorState()).thenReturn(state);
        normal = findStarts();
    }

    @AfterClass
    public static void close() throws IOException {
        if (hooks != null) {
            hooks.reset(OceanMonumentStructure.class);
        }
        if (storage != null) {
            storage.close();
        }
        if (resources != null) {
            resources.close();
        }
        if (game != null) {
            game.close();
        }
    }

    /** A mock that remembers no calls, because there are millions. */
    private static <T> T stub(Class<T> type) {
        return mock(type, withSettings().stubOnly());
    }

    private static RegistryAccess.Frozen registries() {
        return game.registries();
    }

    private static LevelHeightAccessor heights() {
        return LevelHeightAccessor.create(source == null ? -64 : source.minY(), source == null ? 384 : source.height());
    }

    /** Some starts of every structure set of a normal world. */
    private static Map<String, List<StructureStart>> findStarts() {
        Map<String, List<StructureStart>> found = new LinkedHashMap<>();
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            List<StructureStart> starts = new ArrayList<>();
            for (ChunkPos chunk : candidates(set.value())) {
                StructureStart start = normalStart(set.value(), chunk);
                if (start != null && starts.size() < STARTS) {
                    starts.add(start);
                }
                if (starts.size() == STARTS) {
                    break;
                }
            }
            found.put(set.unwrapKey().orElseThrow().identifier().toString(), starts);
        }
        return found;
    }

    private static List<ChunkPos> candidates(StructureSet set) {
        if (set.placement() instanceof ConcentricRingsStructurePlacement rings) {
            return state.getRingPositionsFor(rings);
        }
        RandomSpreadStructurePlacement spread = (RandomSpreadStructurePlacement) set.placement();
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = -CELLS; x <= CELLS; x++) {
            for (int z = -CELLS; z <= CELLS; z++) {
                chunks.add(spread.getPotentialStructureChunk(SEED, x * spread.spacing(), z * spread.spacing()));
            }
        }
        return chunks;
    }

    private static StructureStart normalStart(StructureSet set, ChunkPos chunk) {
        return !set.placement().isStructureChunk(state, chunk.x(), chunk.z()) ? null : set.tryGenerateStartInChunk(generator, registries(), state, chunk,
                heights(), templates, Level.OVERWORLD, state.randomState().createClimateSampler(SamplerContext.EMPTY_UNCACHED));
    }

    private static NativeLandStage<IrisDimension> stage(LandRuntime land) {
        IrisLandPolicy policy = policy(land);
        NativeLandStage<IrisDimension> stage = new NativeLandStage<>(level, policy, () -> true);
        if (land != null) {
            stage.structures().install(policy);
        }
        return stage;
    }

    private static IrisLandPolicy policy(LandRuntime land) {
        IrisComplex complex = stub(IrisComplex.class);
        when(complex.getLand()).thenReturn(land);
        Engine engine = stub(Engine.class);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        when(engine.getCacheID()).thenReturn(1);
        doAnswer(call -> {
            land.beards(call.getArgument(0));
            return null;
        }).when(engine).setLandBeards(any());
        return new IrisLandPolicy(() -> engine);
    }

    /** Lets the game make every start but those of some chunks. */
    private static void publish(NativeLandStage<IrisDimension> stage, Set<ChunkPos> cancelled) {
        StructureManager manager = level.structureManager();
        doAnswer(call -> {
            ChunkAccess chunk = stub(ChunkAccess.class);
            when(chunk.getPos()).thenReturn(new ChunkPos(call.getArgument(0), call.getArgument(1)));
            return chunk;
        }).when(level).getChunk(anyInt(), anyInt(), any());
        doAnswer(call -> {
            Structure structure = call.getArgument(0);
            ChunkPos chunk = call.<ChunkAccess>getArgument(1).getPos();
            return cancelled.contains(chunk) ? null : stage.structures().starts(chunk).stream()
                    .filter(start -> start.getStructure() == structure).findFirst().orElse(null);
        }).when(manager).getStartForStructure(any(), any());
    }

    private static GameLand land(int borderX, LandBend bend) {
        return new GameLand(OVERWORLD, source, OFFSET, borderX, bend);
    }

    private static StructureStart start(NativeLandStage<IrisDimension> stage, StructureStart like) {
        return stage.structures().starts(like.getChunkPos()).stream().filter(start -> start.getStructure() == like.getStructure()).findFirst().orElse(null);
    }

    private static List<StructureStart> starts(Predicate<StructureStart> wanted) {
        return normal.values().stream().flatMap(List::stream).filter(wanted).toList();
    }

    private static String name(StructureStart start) {
        return registries().lookupOrThrow(Registries.STRUCTURE).getKey(start.getStructure()) + " in chunk " + start.getChunkPos();
    }

    private static StructurePieceSerializationContext saving() {
        return new StructurePieceSerializationContext(registries(), templates);
    }

    @Test
    public void startsAreThoseOfANormalWorldMovedByTheOffset() {
        NativeLandStage<IrisDimension> stage = stage(land(EVERYWHERE, (x, z) -> 0));
        List<String> differences = new ArrayList<>();
        for (StructureStart expected : starts(start -> true)) {
            StructureStart found = start(stage, expected);
            if (found == null || found.getPieces().size() != expected.getPieces().size()) {
                differences.add(name(expected) + ": " + (found == null ? "missing" : found.getPieces().size() + " pieces"));
                continue;
            }
            assertTrue(stage.owns(found));
            assertFalse(name(expected), stage.structures().place(found).isBent(found));
            for (int i = 0; i < expected.getPieces().size(); i++) {
                compare(stage, name(expected) + ", piece " + i, expected.getPieces().get(i), found.getPieces().get(i), differences);
            }
        }
        assertEquals(List.of(), differences);
        Set<String> seen = new HashSet<>();
        normal.forEach((set, starts) -> {
            if (!starts.isEmpty()) {
                seen.add(set.substring("minecraft:".length()));
            }
        });
        System.out.println("structure sets compared: " + seen.size() + " of " + normal.size() + ", " + starts(start -> true).size() + " starts, " + normal.keySet());
        assertTrue(seen.toString(), seen.containsAll(List.of("villages", "strongholds", "mineshafts", "ancient_cities", "ocean_monuments", "trial_chambers")));
    }

    private static void compare(NativeLandStage<IrisDimension> stage, String name, StructurePiece expected, StructurePiece found, List<String> differences) {
        int moved = found.getBoundingBox().minY() - expected.getBoundingBox().minY();
        if (moved != (expected instanceof IglooPieces.IglooPiece ? 0 : OFFSET)) {
            differences.add(name + ": moved by " + moved);
        }
        if (expected instanceof PoolElementStructurePiece pool) {
            List<Integer> want = pool.getJunctions().stream().map(junction -> junction.getSourceGroundY() + OFFSET).toList();
            List<Integer> have = ((PoolElementStructurePiece) found).getJunctions().stream().map(JigsawJunction::getSourceGroundY).toList();
            if (!want.equals(have)) {
                differences.add(name + ": its junctions stay behind");
            }
        }
        stage.move(found, -moved);
        CompoundTag want = expected.createTag(saving());
        CompoundTag have = found.createTag(saving());
        if (!want.equals(have)) {
            differences.add(name + ": " + want + " is " + have);
        }
        stage.move(found, moved);
    }

    @Test
    public void groundFollowsStructuresAsInANormalWorld() throws ReflectiveOperationException {
        GameLand land = land(EVERYWHERE, (x, z) -> 0);
        stage(land);
        LandComparison comparison = new LandComparison(game, OVERWORLD, LandDimension.NORMAL, SEED);
        Set<ChunkPos> chunks = new HashSet<>();
        for (StructureStart start : starts(start -> start.getStructure().terrainAdaptation() != TerrainAdjustment.NONE)) {
            BoundingBox box = start.getBoundingBox();
            for (ChunkPos chunk : List.of(start.getChunkPos(), new ChunkPos(box.minX() >> 4, box.maxZ() >> 4))) {
                if (chunks.size() == GROUND_CHUNKS || !chunks.add(chunk)) {
                    continue;
                }
                LandBeard beard = land.beard(chunk.x(), chunk.z());
                assertEquals(name(start) + " at " + chunk, describe(normalGround(chunk)), beard == null ? List.of() : describe(beard));
                if (beard != null && !beard.pieces().isEmpty()) {
                    comparison.compare(chunk.x(), chunk.z(), beard);
                }
            }
        }
        System.out.println("ground of " + chunks.size() + " chunks, " + comparison.shapedBlocks + " blocks shaped by structures, " + comparison);
        assertTrue(comparison.toString(), comparison.isEqual());
        assertTrue("only " + comparison.shapedBlocks, comparison.shapedBlocks > 500L);
    }

    /** What the game itself collects from the starts that reach into a chunk. */
    private static Beardifier normalGround(ChunkPos chunk) {
        List<StructureStart> around = new ArrayList<>();
        for (int x = chunk.x() - 8; x <= chunk.x() + 8; x++) {
            for (int z = chunk.z() - 8; z <= chunk.z() + 8; z++) {
                for (Holder<StructureSet> set : state.possibleStructureSets()) {
                    StructureStart start = normalStart(set.value(), new ChunkPos(x, z));
                    if (start != null && start.getStructure().terrainAdaptation() != TerrainAdjustment.NONE
                            && start.getBoundingBox().intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ())) {
                        around.add(start);
                    }
                }
            }
        }
        StructureManager manager = stub(StructureManager.class);
        when(manager.startsForStructure(anyInt(), anyInt(), ArgumentMatchers.<Predicate<Structure>>any())).thenReturn(around);
        return Beardifier.forStructuresInChunk(manager, chunk);
    }

    @SuppressWarnings("unchecked")
    private static List<String> describe(Beardifier beard) throws ReflectiveOperationException {
        Field pieces = Beardifier.class.getDeclaredField("pieces");
        Field junctions = Beardifier.class.getDeclaredField("junctions");
        pieces.setAccessible(true);
        junctions.setAccessible(true);
        List<String> lines = new ArrayList<>();
        for (Beardifier.Rigid piece : (List<Beardifier.Rigid>) pieces.get(beard)) {
            BoundingBox box = piece.box();
            lines.add(describe(new LandBeard.Piece(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ(),
                    LandBeard.Adjustment.valueOf(piece.terrainAdjustment().name()), piece.groundLevelDelta())));
        }
        for (JigsawJunction junction : (List<JigsawJunction>) junctions.get(beard)) {
            lines.add(describe(new LandBeard.Junction(junction.getSourceX(), junction.getSourceGroundY(), junction.getSourceZ())));
        }
        return lines.stream().sorted().toList();
    }

    private static List<String> describe(LandBeard beard) {
        List<String> lines = new ArrayList<>();
        beard.pieces().forEach(piece -> lines.add(describe(piece)));
        beard.junctions().forEach(junction -> lines.add(describe(junction)));
        return lines.stream().sorted().toList();
    }

    private static String describe(Record part) {
        return part.toString();
    }

    @Test
    public void structuresOnASlopeMoveWithTheirGround() {
        LandBend slope = (x, z) -> Math.floorMod(x, 256) / 8;
        GameLand land = land(EVERYWHERE, slope);
        NativeLandStage<IrisDimension> stage = stage(land);
        Set<Integer> heights = new HashSet<>();
        int streets = 0;
        for (StructureStart village : normal.get("minecraft:villages")) {
            StructureStart found = start(stage, village);
            for (int i = 0; i < village.getPieces().size(); i++) {
                PoolElementStructurePiece piece = (PoolElementStructurePiece) village.getPieces().get(i);
                int moved = found.getPieces().get(i).getBoundingBox().minY() - piece.getBoundingBox().minY();
                heights.add(moved);
                if (piece.getElement().getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING) {
                    BoundingBox box = piece.getBoundingBox();
                    int x = box.minX() + box.getXSpan() / 2;
                    LandColumn column = land.column(land.lands().getFirst(), x, box.minZ() + box.getZSpan() / 2);
                    int street = box.minY() + piece.getGroundLevelDelta();
                    int depth = column.floor() - street;
                    int water = column.surface() - column.floor();
                    boolean isFloating = water > 0 && street >= column.surface() - 1;
                    int lifted = isFloating ? Math.max(0, slope.shift(x, 0) - water) : slope.shift(x, 0);
                    // What lies deeper than 24 blocks moves less, with the rock around it.
                    if (depth <= 24) {
                        streets++;
                        assertEquals(name(village) + ", " + depth + " below the ground", OFFSET + lifted, moved);
                    } else {
                        System.out.println(name(village) + ": a street " + depth + " below the ground at " + box);
                    }
                }
            }
        }
        assertTrue("villages stay flat: " + heights, heights.size() > 3);
        assertTrue("only " + streets + " streets", streets > 10);
        for (String set : List.of("minecraft:strongholds", "minecraft:mineshafts", "minecraft:ancient_cities", "minecraft:trial_chambers")) {
            for (StructureStart whole : normal.get(set)) {
                StructureStart found = start(stage, whole);
                Set<Integer> moves = new HashSet<>();
                for (int i = 0; i < whole.getPieces().size(); i++) {
                    moves.add(found.getPieces().get(i).getBoundingBox().minY() - whole.getPieces().get(i).getBoundingBox().minY());
                }
                assertEquals(name(whole), 1, moves.size());
            }
        }
    }

    @Test
    public void buriedStructuresStayWholeAcrossABorder() {
        int crossing = 0;
        for (String set : List.of("minecraft:strongholds", "minecraft:trial_chambers")) {
            for (StructureStart whole : normal.get(set)) {
                int home = whole.getChunkPos().getMaxBlockX();
                int borderX = home + (whole.getBoundingBox().maxX() - home) / 2 & -4;
                if (borderX <= home + 1) {
                    continue;
                }
                NativeLandStage<IrisDimension> stage = stage(land(borderX, (x, z) -> (borderX - x) / 8));
                StructureStart found = start(stage, whole);
                assertNotNull(name(whole), found);
                assertTrue(name(whole), stage.structures().place(found).isBent(found));
                Set<Integer> moves = new HashSet<>();
                for (int i = 0; i < whole.getPieces().size(); i++) {
                    moves.add(found.getPieces().get(i).getBoundingBox().minY() - whole.getPieces().get(i).getBoundingBox().minY());
                }
                assertEquals(name(whole) + " moves by " + moves, 1, moves.size());
                crossing++;
            }
        }
        assertTrue("only " + crossing, crossing > 1);
    }

    @Test
    public void aVillageOnABentSlopeStandsOnTheGround() {
        LandBend slope = (x, z) -> Math.abs(Math.floorMod(x, 96) - 48) / 2;
        int normally = openFloors((x, z) -> 0, false);
        int tilted = openFloors(slope, false);
        int fitted = openFloors(slope, true);
        System.out.println("open columns of a village: " + normally + " normally, " + tilted + " on the slope, " + fitted + " after the ground was fitted");
        assertTrue("the slope opens only " + tilted, tilted > 20);
        assertTrue(fitted + " columns stay open", fitted <= normally);
    }

    /** Fits the ground of a village and counts the columns of its houses with nothing right below the floor. A building itself adds nothing there. */
    private static int openFloors(LandBend bend, boolean isFitted) {
        GameLand land = land(EVERYWHERE, bend);
        NativeLandStage<IrisDimension> stage = stage(land);
        // The flattest one: on a steep mountain the houses lie over streets.
        StructureStart village = start(stage, normal.get("minecraft:villages").stream().min(Comparator.comparingInt(start -> start.getBoundingBox().getYSpan())).orElseThrow());
        LandFeatureWorld world = bareWorld(land, village.getBoundingBox());
        if (isFitted && stage.structures().place(village).isBent(village)) {
            fitGround(world, land, bend, village);
        }
        // A street follows the ground by itself, and a house over a street has the street below it.
        Set<Long> streets = new HashSet<>();
        Map<Long, NativeStructureTemplateOccupancy.LowestCell> lowest = new HashMap<>();
        for (StructurePiece piece : village.getPieces()) {
            PoolElementStructurePiece building = (PoolElementStructurePiece) piece;
            boolean isRigid = building.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
            int floor = building.getBoundingBox().minY() + building.getGroundLevelDelta();
            WorldGenRegion region = world.region(building.getPosition().getX() >> 4, building.getPosition().getZ() >> 4);
            Map<Long, NativeStructureTemplateOccupancy.OccupancyCell> cells = NativeStructureTemplateOccupancy.resolve(region, building,
                    building.getPosition(), building.getBoundingBox(), () -> templates, position -> true, amount -> {
                    }).cells();
            for (NativeStructureTemplateOccupancy.LowestCell cell : NativeStructureTemplateOccupancy.lowestFoundationCells(cells).values()) {
                long column = BlockPos.asLong(cell.x(), 0, cell.z());
                if (!isRigid) {
                    streets.add(column);
                } else if (cell.y() <= floor) {
                    lowest.merge(column, cell, (first, second) -> first.y() <= second.y() ? first : second);
                }
            }
        }
        lowest.keySet().removeAll(streets);
        return (int) lowest.values().stream().filter(cell -> world.block(cell.x(), cell.y() - 1, cell.z()).isAir()).count();
    }

    /** The land around a structure without the structure. */
    private static LandFeatureWorld bareWorld(GameLand land, BoundingBox box) {
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int x = (box.minX() >> 4) - 3; x <= (box.maxX() >> 4) + 3; x++) {
            for (int z = (box.minZ() >> 4) - 3; z <= (box.maxZ() >> 4) + 3; z++) {
                chunks.put(ChunkPos.pack(x, z), bare(land, x, z));
            }
        }
        return new LandFeatureWorld(new LandFeatureWorld.Options(registries(), type, generator, SEED, () -> 63 + OFFSET, templates), chunks);
    }

    /** Does to the ground of a structure what a chunk does before its pieces are placed, in every chunk it can reach. */
    private static void fitGround(LandFeatureWorld world, GameLand land, LandBend bend, StructureStart start) {
        List<NativeStructureTerrainIntegrator.TerrainTarget> targets = List.of(new NativeStructureTerrainIntegrator.TerrainTarget("structure", start, StructureTerrainSettings.SOURCE));
        IntBinaryOperator ground = (x, z) -> LandMover.move(land.chunk(land.lands().getFirst(), x >> 4, z >> 4), bend, x & 15, z & 15).ground() - 1 + OFFSET;
        BoundingBox box = start.getBoundingBox();
        for (int x = (box.minX() >> 4) - 1; x <= (box.maxX() >> 4) + 1; x++) {
            for (int z = (box.minZ() >> 4) - 1; z <= (box.maxZ() >> 4) + 1; z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                BoundingBox area = new BoundingBox(chunk.getMinBlockX(), type.minY() + 1, chunk.getMinBlockZ(), chunk.getMaxBlockX(), type.minY() + type.height() - 1, chunk.getMaxBlockZ());
                WorldGenRegion region = world.region(x, z);
                NativeStructureSurfaceFitter.prepareSurfaceStructures(region, area, targets, ground, NativeStructureSurfaceFitter.SeaSurface.NONE, StructureWater.DRY, (blockX, blockZ, surfaceY, submerged) -> SOIL);
                NativeStructurePostProcessor.prepareTerrain(region, area, targets, null, StructureWater.DRY);
            }
        }
    }

    /** The ground follows the blocks of the tents. The box around a camp is mostly land that nothing stands on. */
    @Test
    public void aCampOnHillsMovesTheGroundRightAroundItsPiecesAlone() {
        LandBend hills = (x, z) -> (int) Math.round(12 + 7 * Math.sin(x / 13D) + 6 * Math.cos(z / 11D));
        GameLand land = land(EVERYWHERE, hills);
        NativeLandStage<IrisDimension> stage = stage(land);
        List<StructureStart> camps = normal.get("minecraft:abandoned_camp");
        assertFalse(camps.isEmpty());
        for (StructureStart normally : camps) {
            StructureStart camp = start(stage, normally);
            LandFeatureWorld natural = bareWorld(land, camp.getBoundingBox());
            LandFeatureWorld fitted = bareWorld(land, camp.getBoundingBox());
            fitGround(fitted, land, hills, camp);
            Set<Long> built = columns(fitted, camp);
            BoundingBox box = camp.getBoundingBox();
            int moved = 0;
            int furthest = 0;
            int highest = 0;
            for (int x = box.minX() - 16; x <= box.maxX() + 16; x++) {
                for (int z = box.minZ() - 16; z <= box.maxZ() + 16; z++) {
                    int change = Math.abs(top(natural, x, z) - top(fitted, x, z));
                    if (change > 0) {
                        moved++;
                        highest = Math.max(highest, change);
                        furthest = Math.max(furthest, distance(built, x, z));
                    }
                }
            }
            System.out.println(name(camp) + ": " + camp.getPieces().size() + " pieces on " + built.size() + " columns in " + box.getXSpan() + "x" + box.getZSpan() + ", ground moved in "
                    + moved + " columns, up to " + highest + " blocks and " + furthest + " columns from a piece");
            assertTrue(name(camp) + " moves ground " + furthest + " columns away", furthest <= 12);
            assertTrue(name(camp) + " moves ground by " + highest, highest <= 6);
        }
    }

    /** The columns the pieces of a start put a block in. */
    private static Set<Long> columns(LandFeatureWorld world, StructureStart start) {
        Set<Long> columns = new HashSet<>();
        for (StructurePiece piece : start.getPieces()) {
            PoolElementStructurePiece pool = (PoolElementStructurePiece) piece;
            WorldGenRegion region = world.region(pool.getPosition().getX() >> 4, pool.getPosition().getZ() >> 4);
            NativeStructureTemplateOccupancy.lowestCells(NativeStructureTemplateOccupancy.resolve(region, pool, pool.getPosition(), pool.getBoundingBox(), () -> templates,
                    position -> true, amount -> {
                    }).cells()).values().forEach(cell -> columns.add(BlockPos.asLong(cell.x(), 0, cell.z())));
        }
        return columns;
    }

    private static int top(LandFeatureWorld world, int x, int z) {
        int y = type.minY() + type.height() - 1;
        while (y > type.minY() && world.block(x, y, z).isAir()) {
            y--;
        }
        return y;
    }

    private static int distance(Set<Long> columns, int x, int z) {
        return columns.stream().mapToInt(column -> Math.max(Math.abs(BlockPos.getX(column) - x), Math.abs(BlockPos.getZ(column) - z))).min().orElseThrow();
    }

    /** The land of a chunk after the bend, as stone and water. */
    private static ProtoChunk bare(GameLand land, int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, LevelHeightAccessor.create(type.minY(), type.height()),
                PalettedContainerFactory.create(registries()), null);
        BlockStates states = source.states();
        LandMover.write(land.chunk(land.lands().getFirst(), chunkX, chunkZ), states, land::shift, OFFSET, new LandMover.Target() {
            @Override
            public void block(int x, int worldY, int z, int block) {
                if (chunk.isInsideBuildHeight(worldY) && (states.blocksMotion(block) || states.isWet(block))) {
                    BlockState state = (states.isWet(block) ? Blocks.WATER : Blocks.STONE).defaultBlockState();
                    chunk.getSection(chunk.getSectionIndex(worldY)).setBlockState(x, worldY & 15, z, state, false);
                }
            }

            @Override
            public void update(int x, int worldY, int z) {
            }
        });
        return LandFeatureWorld.ready(chunk);
    }

    /** The game itself says which chunks have to know a structure. */
    @Test
    public void chunksWhoseGroundFollowsAVillageKnowIt() {
        NativeLandStage<IrisDimension> stage = stage(land(EVERYWHERE, (x, z) -> 0));
        StructureStart village = start(stage, normal.get("minecraft:villages").getFirst());
        ChunkPos origin = village.getChunkPos();
        ChunkAccess empty = stub(ChunkAccess.class);
        ChunkAccess home = stub(ChunkAccess.class);
        when(home.getAllStarts()).thenReturn(Map.of(village.getStructure(), village));
        when(home.getStartForStructure(village.getStructure())).thenReturn(village);
        WorldGenLevel world = stub(WorldGenLevel.class);
        when(world.registryAccess()).thenReturn(registries());
        when(world.getChunk(anyInt(), anyInt())).thenAnswer(call -> origin.equals(new ChunkPos(call.getArgument(0), call.getArgument(1))) ? home : empty);
        when(world.getChunk(anyInt(), anyInt(), any())).thenAnswer(call -> origin.equals(new ChunkPos(call.getArgument(0), call.getArgument(1))) ? home : empty);
        Set<ChunkPos> expected = new HashSet<>();
        Set<ChunkPos> found = new HashSet<>();
        Set<ChunkPos> built = new HashSet<>();
        for (int x = origin.x() - 8; x <= origin.x() + 8; x++) {
            for (int z = origin.z() - 8; z <= origin.z() + 8; z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                ChunkAccess target = stub(ChunkAccess.class);
                when(target.getPos()).thenReturn(chunk);
                generator.createReferences(world, references(expected, chunk), target);
                NativeStructureReferenceRepair.createReferences(stub(StructureReferencePolicy.class), world, references(found, chunk), target, stage::owns);
                if (village.getPieces().stream().anyMatch(piece -> piece.isCloseToChunk(chunk, 0))) {
                    built.add(chunk);
                }
            }
        }
        assertEquals(expected, found);
        assertTrue(found.size() + " chunks know it and " + built.size() + " have a part of it", found.size() > built.size());
    }

    private static StructureManager references(Set<ChunkPos> known, ChunkPos chunk) {
        StructureManager manager = stub(StructureManager.class);
        doAnswer(call -> known.add(chunk)).when(manager).addReferenceForStructure(any(), anyLong(), any());
        return manager;
    }

    @Test
    public void savedMonumentsReturnToTheirHeight() {
        NativeLandStage<IrisDimension> stage = stage(land(EVERYWHERE, (x, z) -> 0));
        StructureStart monument = start(stage, normal.get("minecraft:ocean_monuments").getFirst());
        StructureStart loaded = StructureStart.load(saving(), monument.createTag(saving(), monument.getChunkPos()), SEED, monument.getStructure());
        assertEquals(monument.getBoundingBox(), loaded.getBoundingBox());
        assertEquals(27, loaded.getBoundingBox().minY());
        assertEquals(rooms(monument), rooms(loaded));
    }

    private static List<BoundingBox> rooms(StructureStart monument) {
        return NativeStructureVerticalPlacer.monumentChildPieces((OceanMonumentPieces.MonumentBuilding) monument.getPieces().getFirst()).stream()
                .map(StructurePiece::getBoundingBox).toList();
    }

    @Test
    public void searchFindsStructuresOfTheLandAlone() {
        StructureStart village = normal.get("minecraft:villages").getFirst();
        Holder<Structure> wanted = registries().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(village.getStructure());
        BlockPos beside = village.getChunkPos().getMiddleBlockPosition(64);
        NativeLandStage<IrisDimension> everywhere = stage(land(EVERYWHERE, (x, z) -> 0));
        publish(everywhere, Set.of());
        NativeStructureVanillaLocator.Candidate found = everywhere.locate(HolderSet.direct(wanted), null, beside, 50, false);
        assertNotNull(found);
        assertEquals(village.getChunkPos(), ChunkPos.containing(found.result().getFirst()));
        NativeLandStage<IrisDimension> west = stage(land(beside.getX() - 200, (x, z) -> 0));
        publish(west, Set.of());
        assertFalse(west.owns(village));
        assertEquals(List.of(), west.structures().starts(village.getChunkPos()));
        NativeStructureVanillaLocator.Candidate further = west.locate(HolderSet.direct(wanted), null, beside, 50, false);
        assertTrue(further == null || further.result().getFirst().getX() < beside.getX() - 200 + 16);
    }

    @Test
    public void searchGoesOnWhenAPluginCancelledTheNearestStart() {
        StructureStart village = normal.get("minecraft:villages").getFirst();
        Holder<Structure> wanted = registries().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(village.getStructure());
        NativeLandStage<IrisDimension> stage = stage(land(EVERYWHERE, (x, z) -> 0));
        publish(stage, Set.of(village.getChunkPos()));
        NativeStructureVanillaLocator.Candidate found = stage.locate(HolderSet.direct(wanted), null, village.getChunkPos().getMiddleBlockPosition(64), 50, false);
        assertNotNull(found);
        assertNotEquals(village.getChunkPos(), ChunkPos.containing(found.result().getFirst()));
    }

    /** The game knows a structure for eight chunks around its start, so nothing of a larger one is published. */
    @Test
    public void startsThatReachTooFarAreNowhere() {
        StructureStart village = normal.get("minecraft:villages").getFirst();
        ChunkPos chunk = village.getChunkPos();
        GameLand land = land(EVERYWHERE, (x, z) -> 0);
        NativeLandStage<IrisDimension> stage = stage(land);
        assertTrue(knows(stage.structures(), village));
        assertFalse(land.beard(chunk.x(), chunk.z()).pieces().isEmpty());
        NativeLandStarts far = mock(NativeLandStarts.class, delegatesTo(stage));
        doAnswer(call -> {
            List<StructureStart> starts = stage.starts(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3));
            starts.forEach(start -> start.getPieces().getLast().move(400, 0, 0));
            return starts;
        }).when(far).starts(any(), any(), any(), any());
        IrisLandPolicy policy = policy(land);
        NativeLandStructures<IrisDimension> structures = new NativeLandStructures<>(policy, far);
        structures.install(policy);
        LandBeard beard = land.beard(chunk.x(), chunk.z());
        assertEquals("published 0, known false, ground of 0 pieces", "published " + structures.starts(chunk).size() + ", known " + knows(structures, village)
                + ", ground of " + (beard == null ? 0 : beard.pieces().size()) + " pieces");
    }

    /** A whole start costs many times what the question costs whether a structure can stand somewhere. */
    @Test
    public void searchMakesOnlyTheStartsItFinds() {
        GameLand land = land(EVERYWHERE, (x, z) -> 0);
        NativeLandStage<IrisDimension> stage = stage(land);
        AtomicInteger made = new AtomicInteger();
        NativeLandStarts counting = mock(NativeLandStarts.class, delegatesTo(stage));
        doAnswer(call -> {
            made.incrementAndGet();
            return stage.starts(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3));
        }).when(counting).starts(any(), any(), any(), any());
        NativeLandStructures<IrisDimension>.Place place = new NativeLandStructures<>(policy(land), counting).places().getFirst();
        Structure wanted = normal.get("minecraft:villages").getFirst().getStructure();
        StructureSet villages = registries().lookupOrThrow(Registries.STRUCTURE_SET).getValueOrThrow(BuiltinStructureSets.VILLAGES);
        Set<ChunkPos> expected = new HashSet<>();
        Set<ChunkPos> found = new HashSet<>();
        for (ChunkPos chunk : candidates(villages)) {
            StructureStart start = normalStart(villages, chunk);
            if (start != null && start.getStructure() == wanted) {
                expected.add(chunk);
            }
            if (place.starts(chunk, wanted)) {
                found.add(chunk);
            }
        }
        assertEquals(expected, found);
        assertEquals(expected.size(), made.get());
    }

    /** Each question about Iris' own ground can wait for the ground at that place. */
    @Test
    public void searchOnIrisGroundLeavesOutTheLandAndWhatIsFartherAway() {
        StructureStart village = normal.get("minecraft:villages").getFirst();
        HolderSet<Structure> wanted = HolderSet.direct(registries().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(village.getStructure()));
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) registries().lookupOrThrow(Registries.STRUCTURE_SET)
                .getValueOrThrow(BuiltinStructureSets.VILLAGES).placement();
        int border = village.getChunkPos().getMiddleBlockX() + 500;
        BlockPos origin = new BlockPos(border + 400, 64, village.getChunkPos().getMiddleBlockZ());
        NativeLandStage<IrisDimension> stage = stage(land(border, (x, z) -> 0));
        publish(stage, Set.of());
        Set<ChunkPos> asked = new HashSet<>();
        Set<ChunkPos> own = new HashSet<>();
        StructureManager manager = level.structureManager();
        doAnswer(call -> {
            asked.add(call.getArgument(0));
            return own.contains(call.<ChunkPos>getArgument(0)) ? StructureCheckResult.START_PRESENT : StructureCheckResult.START_NOT_PRESENT;
        }).when(manager).checkStructurePresence(any(), any(), any(), anyBoolean());

        BlockPos ofLand = stage.locate(wanted, null, origin, 50, false).result().getFirst();
        assertEquals(ofLand, stage.locate(wanted, wanted, origin, 50, false).result().getFirst());
        assertFalse(asked.isEmpty());
        assertEquals("in land", List.of(), asked.stream().filter(chunk -> chunk.getMaxBlockX() + 48 < border).toList());
        double far = 1.5 * (distance(origin, ofLand) + 2 * 16 * placement.spacing());
        assertEquals("too far", List.of(), asked.stream().filter(chunk -> distance(origin, chunk.getWorldPosition()) > far).toList());

        ChunkPos nearest = asked.stream().min(Comparator.comparingDouble(chunk -> distance(origin, chunk.getWorldPosition()))).orElseThrow();
        assertTrue(distance(origin, nearest.getWorldPosition()) < distance(origin, ofLand));
        own.add(nearest);
        assertEquals(placement.getLocatePos(nearest), stage.locate(wanted, wanted, origin, 50, false).result().getFirst());
    }

    private static double distance(BlockPos from, BlockPos to) {
        return Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
    }

    private static boolean knows(NativeLandStructures<IrisDimension> structures, StructureStart start) {
        return structures.places().getFirst().starts(start.getChunkPos(), start.getStructure());
    }

    @Test
    public void worldsWithoutLandHaveNoStarts() {
        NativeLandStage<IrisDimension> none = stage(null);
        StructureStart village = normal.get("minecraft:villages").getFirst();
        assertEquals(List.of(), none.structures().places());
        assertEquals(List.of(), none.structures().starts(village.getChunkPos()));
        assertFalse(none.owns(village));
    }
}
