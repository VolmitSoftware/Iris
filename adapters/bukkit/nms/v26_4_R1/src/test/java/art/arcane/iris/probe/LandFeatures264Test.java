package art.arcane.iris.probe;

import art.arcane.volmlib.nativelib.minecraft26_2.land.NativeLandFeatureStage;
import art.arcane.volmlib.nativelib.terrain.NativeBlockChangeSet;
import art.arcane.volmlib.nativelib.terrain.NativePlacementFailures;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeatureControl;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeaturePolicy;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandPolicy;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeImportedFeatureStage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntBinaryOperator;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Features of a moved land against the same chunks as the game decorates them in the land's own dimension. */
public final class LandFeatures264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();
    @ClassRule
    public static final TemporaryFolder temporary = new TemporaryFolder();

    private static final IntBinaryOperator ALL_LAND = (x, z) -> 0;
    private static final IntBinaryOperator NONE = (x, z) -> 0;
    private static final int IRIS_SEA = 50;

    private static HeadlessNativeRegistries game;
    private static LevelStorageSource.LevelStorageAccess storage;
    private static StructureTemplateManager templates;

    @BeforeClass
    public static void open() throws IOException {
        game = HeadlessNativeRegistries.load(Map.of());
        storage = LevelStorageSource.createDefault(temporary.newFolder().toPath()).createAccess("features");
        templates = new StructureTemplateManager(game.resources(), storage, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK);
    }

    @AfterClass
    public static void close() throws IOException {
        storage.close();
        game.close();
    }

    @After
    public void forgetFailures() {
        NativePlacementFailures.register(null);
    }

    @Test
    public void overworldIsEqual() {
        Set<String> placed = new TreeSet<>();
        for (int[] place : new int[][]{{40, -60}, {-364, -588}, {-476, -588}, {-336, 560}}) {
            placed.addAll(compare("minecraft:overworld", 8_675_309L, place[0], place[1], -12));
        }
        assertTrue(placed.toString(), placed.containsAll(Set.of("coal_ore", "deepslate_diamond_ore", "oak_log", "spruce_leaves", "amethyst_cluster", "snow", "blue_ice", "moss_block", "pointed_dripstone", "sculk")));
    }

    @Test
    public void netherIsEqual() {
        Set<String> placed = compare("minecraft:the_nether", 0L, 5, 9, 19);
        assertTrue(placed.toString(), placed.containsAll(Set.of("nether_quartz_ore", "glowstone", "ancient_debris")));
    }

    @Test
    public void endIsEqual() {
        assertTrue(compare("minecraft:the_end", 0L, 2, 1, 7).contains("obsidian"));
        assertTrue(compare("minecraft:the_end", 0L, 80, -75, -5).contains("chorus_plant"));
    }

    /** Decorates 3 x 3 chunks in both worlds and gives the names of the blocks that features placed. */
    private static Set<String> compare(String dimension, long seed, int chunkX, int chunkZ, int offset) {
        Scene scene = new Scene(dimension, seed, chunkX, chunkZ, offset, ALL_LAND, NONE);
        scene.decorateNormal();
        scene.decorateLand(scene.landRegions());
        List<String> differences = new ArrayList<>();
        for (int x = chunkX - 1; x <= chunkX + 1; x++) {
            for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                scene.compare(x, z, differences);
            }
        }
        assertEquals(dimension + " at " + chunkX + ", " + chunkZ, "", differences.stream().limit(20).collect(Collectors.joining("\n")));
        return scene.placed(scene.normal, scene.source).values().stream().map(LandFeatures264Test::name).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    public void landFeaturesDoNotRootInIris() {
        Scene scene = new Scene("minecraft:overworld", 8_675_309L, 0, 0, -12, (x, z) -> x < 8 ? 0 : -1, NONE);
        scene.decorateLand(scene.landRegions());
        Map<BlockPos, BlockState> placed = scene.placed(scene.moved, scene.untouched);
        assertStaysOutside(placed, scene, true);
        assertTrue(placed.keySet().stream().anyMatch(position -> position.getX() < 8));
    }

    @Test
    public void irisFeaturesDoNotRootInLand() {
        Scene scene = new Scene("minecraft:overworld", 8_675_309L, 0, 0, -12, (x, z) -> x < 8 ? 0 : -1, NONE);
        scene.moved.forEach((key, chunk) -> LandFeatureWorld.setBiomes(chunk, scene.source.get(key), -12));
        NativeImportedFeatureStage<Object> stage = new NativeImportedFeatureStage<>(imported(scene));
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                WorldGenLevel region = scene.landWorld.region(x, z);
                stage.prepare(region);
                stage.run(region, scene.landWorld.chunk(x, z), scene.generator);
            }
        }
        Map<BlockPos, BlockState> placed = scene.placed(scene.moved, scene.untouched);
        assertStaysOutside(placed, scene, false);
        assertTrue(placed.keySet().stream().anyMatch(position -> position.getX() >= 8));
    }

    /** Every block across the border hangs in the air, and the ground there is as it was. */
    private static void assertStaysOutside(Map<BlockPos, BlockState> placed, Scene scene, boolean land) {
        List<String> rooted = new ArrayList<>();
        Set<String> hanging = new TreeSet<>();
        placed.forEach((position, state) -> {
            if (position.getX() < 8 == land) {
                return;
            }
            BlockState before = scene.untouched.get(ChunkPos.pack(position.getX() >> 4, position.getZ() >> 4)).getBlockState(position);
            if (!before.isAir()) {
                rooted.add(name(state) + " replaces " + name(before) + " at " + position.toShortString());
            } else if (state.getBlock() instanceof VegetationBlock) {
                rooted.add(name(state) + " grows at " + position.toShortString());
            }
            hanging.add(name(state));
        });
        assertEquals(List.of(), rooted);
        assertEquals(Set.of(), hanging.stream().filter(name -> !name.endsWith("leaves") && !name.equals("vine")).collect(Collectors.toSet()));
    }

    @Test
    public void plantsStandOnBentGround() {
        Scene scene = new Scene("minecraft:overworld", 8_675_309L, 0, 0, -12, ALL_LAND, (x, z) -> Math.floorDiv(x + z, 2));
        scene.decorateLand(scene.landRegions());
        Map<BlockPos, BlockState> placed = scene.placed(scene.moved, scene.untouched);
        List<String> floating = new ArrayList<>();
        int plants = 0;
        for (Map.Entry<BlockPos, BlockState> block : placed.entrySet()) {
            BlockPos position = block.getKey();
            boolean trunk = block.getValue().is(BlockTags.LOGS);
            if (!trunk && !(block.getValue().getBlock() instanceof VegetationBlock)) {
                continue;
            }
            plants++;
            WorldGenLevel region = scene.landWorld.region(position.getX() >> 4, position.getZ() >> 4);
            if (trunk ? !isHeld(region, position) : !block.getValue().canSurvive(region, position)) {
                floating.add(name(block.getValue()) + " at " + position.toShortString());
            }
        }
        assertTrue("only " + plants, plants > 200);
        assertEquals(List.of(), floating);
    }

    private static boolean isHeld(WorldGenLevel region, BlockPos trunk) {
        for (BlockPos near : BlockPos.betweenClosed(trunk.offset(-1, -1, -1), trunk.offset(1, 0, 1))) {
            BlockState state = region.getBlockState(near);
            if (!near.equals(trunk) && (state.is(BlockTags.LOGS) || near.getY() < trunk.getY() && state.is(BlockTags.DIRT))) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void aFailedFeatureSkipsOnlyItself() {
        List<String> failures = new ArrayList<>();
        NativePlacementFailures.register((failure, kind, id, x, z) -> failures.add(kind + " " + id + " " + failure.getMessage()));
        Scene scene = new Scene("minecraft:overworld", 8_675_309L, 0, 0, -12, ALL_LAND, NONE);
        scene.decorateLand(List.of(refusing(scene.landWorld.region(0, 0), Blocks.SHORT_GRASS)));
        assertFalse(failures.isEmpty());
        assertTrue(failures.toString(), failures.stream().allMatch(failure -> failure.startsWith("land feature minecraft:") && failure.endsWith(" refused")));
        assertEquals(failures.size(), Set.copyOf(failures).size());
        Set<String> placed = scene.placed(scene.moved, scene.untouched).values().stream().map(LandFeatures264Test::name).collect(Collectors.toSet());
        assertFalse(placed.contains("short_grass"));
        assertTrue(placed.toString(), placed.containsAll(Set.of("coal_ore", "oak_log")));
    }

    private static WorldGenLevel refusing(WorldGenLevel world, Block refused) {
        return (WorldGenLevel) Proxy.newProxyInstance(LandFeatures264Test.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("setBlock") && ((BlockState) arguments[1]).is(refused)) {
                throw new IllegalStateException("refused");
            }
            try {
                return method.invoke(world, arguments);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        });
    }

    @Test
    public void aWorldWithoutLandIsNotTouched() {
        NativeLandPolicy<Object> policy = mock(NativeLandPolicy.class, invocation -> {
            if (invocation.getMethod().getName().equals("dimension")) {
                return null;
            }
            throw new AssertionError(invocation.getMethod().getName());
        });
        WorldGenLevel world = mock(WorldGenLevel.class, invocation -> {
            throw new AssertionError(invocation.getMethod().getName());
        });
        NativeLandFeatureStage<Object> stage = new NativeLandFeatureStage<>(policy);
        stage.prepare(world);
        stage.run(world, null, null);
        assertEquals(IRIS_SEA, stage.seaLevel(IRIS_SEA));
        assertEquals(null, stage.generationSettings(null));
    }

    @SuppressWarnings("unchecked")
    private static NativeImportedFeaturePolicy<Object> imported(Scene scene) {
        NativeImportedFeaturePolicy<Object> policy = mock(NativeImportedFeaturePolicy.class, withSettings().stubOnly());
        when(policy.dimension()).thenReturn(scene);
        when(policy.dimensionKey()).thenReturn("test");
        when(policy.control()).thenReturn(new NativeImportedFeatureControl() {
            @Override
            public boolean shouldGenerateFeatures() {
                return true;
            }

            @Override
            public boolean shouldGenerate(String featureKey, int step) {
                return true;
            }
        });
        when(policy.visibleBiomeKeys()).thenReturn(Set.copyOf(scene.policy.land().biomes()));
        when(policy.customBiomeDerivatives()).thenReturn(List.of());
        when(policy.placement(anyInt(), anyInt())).thenReturn(new NativeImportedFeaturePolicy.Placement(false, false, null, null, null, null, step -> true));
        when(policy.trackedBlockPositions(any())).thenReturn(NativeBlockChangeSet.disabled());
        when(policy.land()).thenReturn(scene.policy);
        return policy;
    }

    private static String name(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    /** The land around 3 x 3 chunks at its own heights, and once more moved into a world of Iris. */
    private static final class Scene {
        private final int chunkX;
        private final int chunkZ;
        private final int offset;
        private final ChunkGenerator generator;
        private final Map<Long, ProtoChunk> source = new HashMap<>();
        private final Map<Long, ProtoChunk> normal = new HashMap<>();
        private final Map<Long, ProtoChunk> untouched = new HashMap<>();
        private final Map<Long, ProtoChunk> moved = new HashMap<>();
        private final LandFeaturePolicy policy;
        private final NativeLandFeatureStage<Object> stage;
        private final LandFeatureWorld normalWorld;
        private final LandFeatureWorld landWorld;

        private Scene(String dimension, long seed, int chunkX, int chunkZ, int offset, IntBinaryOperator owner, IntBinaryOperator shift) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.offset = offset;
            RegistryAccess registries = game.registries();
            LevelStem stem = LandGameTerrain.stem(registries, dimension, "minecraft:normal");
            LandGameTerrain terrain = new LandGameTerrain(registries, stem, seed);
            generator = stem.generator();
            DimensionType type = stem.type().value();
            DimensionType wide = wide(type);
            for (int x = chunkX - 2; x <= chunkX + 2; x++) {
                for (int z = chunkZ - 2; z <= chunkZ + 2; z++) {
                    long key = ChunkPos.pack(x, z);
                    source.put(key, terrain.chunk(x, z));
                    normal.put(key, LandFeatureWorld.moved(source.get(key), type, registries, NONE));
                    LandFeatureWorld.setBiomes(normal.get(key), source.get(key), 0);
                    IntBinaryOperator height = (blockX, blockZ) -> offset + shift.applyAsInt(blockX, blockZ);
                    untouched.put(key, LandFeatureWorld.moved(source.get(key), wide, registries, height));
                    moved.put(key, LandFeatureWorld.moved(source.get(key), wide, registries, height));
                }
            }
            policy = new LandFeaturePolicy(new NativeLandPolicy.Land(0, dimension, generator.getBiomeSource().possibleBiomes().stream()
                    .map(LandFeaturePolicy::name).toList(), type.minY(), type.height(), generator.getMinY(), generator.getGenDepth(), generator.getSeaLevel(), offset), source, owner, shift);
            stage = new NativeLandFeatureStage<>(policy);
            normalWorld = new LandFeatureWorld(new LandFeatureWorld.Options(registries, type, generator, seed, generator::getSeaLevel, templates), normal);
            landWorld = new LandFeatureWorld(new LandFeatureWorld.Options(registries, wide, irisGenerator(), seed, () -> stage.seaLevel(IRIS_SEA), templates), moved);
        }

        private ChunkGenerator irisGenerator() {
            ChunkGenerator iris = mock(ChunkGenerator.class, withSettings().stubOnly());
            when(iris.getMinY()).thenReturn(-256);
            when(iris.getGenDepth()).thenReturn(768);
            when(iris.getSeaLevel()).thenAnswer(ignored -> stage.seaLevel(IRIS_SEA));
            when(iris.getBiomeGenerationSettings(any())).thenAnswer(call -> stage.generationSettings(call.<Holder<Biome>>getArgument(0)));
            return iris;
        }

        private static DimensionType wide(DimensionType type) {
            return new DimensionType(type.hasFixedTime(), type.hasSkyLight(), type.hasCeiling(), type.hasEnderDragonFight(), type.coordinateScale(), -256, 768, 768,
                    type.infiniburn(), type.ambientLight(), type.monsterSettings(), type.skybox(), type.cardinalLightType(), type.attributes(), type.timelines(),
                    type.defaultClock());
        }

        private void decorateNormal() {
            StructureManager structures = mock(StructureManager.class);
            for (int x = chunkX - 1; x <= chunkX + 1; x++) {
                for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                    generator.addVanillaDecorations(normalWorld.region(x, z), normalWorld.chunk(x, z), structures);
                    normalWorld.chunk(x, z).setPersistedStatus(ChunkStatus.FEATURES);
                }
            }
        }

        private List<WorldGenLevel> landRegions() {
            List<WorldGenLevel> regions = new ArrayList<>();
            for (int x = chunkX - 1; x <= chunkX + 1; x++) {
                for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                    regions.add(landWorld.region(x, z));
                }
            }
            return regions;
        }

        /** One region decorates the middle chunk, nine all of them. */
        private void decorateLand(List<WorldGenLevel> regions) {
            for (int index = 0; index < regions.size(); index++) {
                int x = regions.size() == 1 ? chunkX : chunkX - 1 + index / 3;
                int z = regions.size() == 1 ? chunkZ : chunkZ - 1 + index % 3;
                stage.prepare(regions.get(index));
                stage.run(regions.get(index), landWorld.chunk(x, z));
                landWorld.chunk(x, z).setPersistedStatus(ChunkStatus.FEATURES);
            }
        }

        private void compare(int x, int z, List<String> differences) {
            ProtoChunk expected = normalWorld.chunk(x, z);
            for (int y = -256; y < 512; y++) {
                for (int column = 0; column < 256; column++) {
                    int blockX = (x << 4) + (column & 15);
                    int blockZ = (z << 4) + (column >> 4);
                    BlockState wanted = expected.isInsideBuildHeight(y - offset) ? normalWorld.block(blockX, y - offset, blockZ) : Blocks.AIR.defaultBlockState();
                    BlockState found = landWorld.block(blockX, y, blockZ);
                    if (wanted != found) {
                        differences.add(found + " instead of " + wanted + " at " + blockX + ", " + (y - offset) + ", " + blockZ);
                    }
                }
            }
            Map<String, String> wanted = new TreeMap<>(normalWorld.notes(x, z, 0));
            Map<String, String> found = new TreeMap<>(landWorld.notes(x, z, offset));
            for (String note : wanted.keySet()) {
                if (!wanted.get(note).equals(found.remove(note))) {
                    differences.add("chunk " + x + ", " + z + " " + note + ": wanted " + wanted.get(note));
                }
            }
            found.forEach((note, text) -> differences.add("chunk " + x + ", " + z + " " + note + ": has " + text));
        }

        private Map<BlockPos, BlockState> placed(Map<Long, ProtoChunk> after, Map<Long, ProtoChunk> before) {
            Map<BlockPos, BlockState> placed = new HashMap<>();
            after.forEach((key, chunk) -> {
                for (int y = chunk.getMinY(); y <= chunk.getMaxY(); y++) {
                    for (int column = 0; column < 256; column++) {
                        BlockPos position = chunk.getPos().getBlockAt(column & 15, y, column >> 4);
                        BlockState state = chunk.getBlockState(position);
                        if (state != before.get(key).getBlockState(position) && !state.isAir()) {
                            placed.put(position, state);
                        }
                    }
                }
            });
            return placed;
        }
    }
}
