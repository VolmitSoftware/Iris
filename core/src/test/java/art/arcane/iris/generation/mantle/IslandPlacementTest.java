package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.FloatingIslandSamples;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.value.OverrideMode;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.structure.object.ObjectMirror;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Floating islands place the recipes of their biome as they place its saved objects, by the same rules as the ground. */
public class IslandPlacementTest {
    private static final String TREE = "procedural/tree";
    private static final String ROCK = "rocks/one";
    private static final int TRUNK = 6;
    private static final int BASE_Y = 100;
    private static final int THICKNESS = 10;
    /** The land far below the islands, which freely floating objects go by. */
    private static final int GROUND = 40;
    private static final int HALF = 9;
    private static final int CHUNKS = 4 * HALF * HALF;

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    @Test
    public void anIslandPlacesTheRecipesOfItsBiome() {
        World world = new World();
        world.target.setProceduralObjects(recipes(tree(1)));

        List<Placed> placed = world.generate();
        assertEquals(CHUNKS, placed.size());
        for (Placed tree : placed) {
            assertEquals(TREE, tree.key());
            assertEquals(BASE_Y + THICKNESS, tree.lowest());
        }
    }

    @Test
    public void theModeDecidesBetweenInheritedRecipesAndOverrides() {
        Map<OverrideMode, Set<String>> expected = Map.of(
                OverrideMode.INHERIT_ONLY, Set.of(TREE),
                OverrideMode.MERGE, Set.of(TREE, ROCK),
                OverrideMode.REPLACE, Set.of(ROCK));
        expected.forEach((mode, keys) -> {
            World world = new World();
            world.target.setProceduralObjects(recipes(tree(1)));
            world.entry.setTopObjectMode(mode).setTopObjectOverrides(new KList<>(tree(1).setPlace(new KList<>(ROCK))));

            assertEquals(mode.name(), keys, keys(world.generate()));
        });
    }

    @Test
    public void anIslandThatInheritsNothingLeavesTheRecipesOut() {
        World world = new World();
        world.target.setProceduralObjects(recipes(tree(1)));
        world.entry.setInheritObjects(false);

        assertTrue(world.generate().isEmpty());
    }

    @Test
    public void separatedPlacementsStandApartInEveryList() {
        for (IslandPart part : IslandPart.values()) {
            World world = new World();
            part.add(world, tree(1).setSeparation(40));

            List<Placed> placed = world.generate();
            assertTrue(part + ": " + placed.size(), placed.size() > 5);
            for (Placed tree : placed) {
                for (Placed other : placed) {
                    assertFalse(part + ": " + tree + " and " + other, tree != other && Math.hypot(tree.x() - other.x(), tree.z() - other.z()) < 40);
                }
            }
        }
    }

    @Test
    public void entriesOfTheSameBiomeKeepTheDistanceBetweenThem() {
        World world = new World();
        IrisFloatingChildBiomes second = new IrisFloatingChildBiomes().setBiome("target");
        world.islands.getFloatingChildBiomes().add(second);
        world.entryAt = (x, z) -> (x >> 3 & 1) == 0 ? world.entry : second;
        world.target.setProceduralObjects(recipes(tree(1).setSeparation(40)));

        List<Placed> placed = world.generate();
        assertTrue(placed.size() + " trees", placed.size() > 5);
        for (Placed tree : placed) {
            for (Placed other : placed) {
                assertFalse(tree + " and " + other, tree != other && Math.hypot(tree.x() - other.x(), tree.z() - other.z()) < 40);
            }
        }
    }

    @Test
    public void chanceNoiseThinsEveryListOut() {
        for (IslandPart part : IslandPart.values()) {
            World world = new World();
            part.add(world, tree(1).setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC)));

            int placed = world.generate().size();
            assertTrue(part + ": " + placed + " of " + CHUNKS, placed > CHUNKS / 5 && placed < CHUNKS * 4 / 5);
        }
    }

    @Test
    public void theDensityOfEveryListVariesWithItsNoise() {
        for (IslandPart part : IslandPart.values()) {
            World world = new World();
            IrisObjectPlacement placement = tree(1);
            placement.setDensityStyle(new IrisStyledRange(1, 9, new IrisGeneratorStyle(NoiseStyle.STATIC)));
            part.add(world, placement);

            Set<Long> perChunk = new HashSet<>(world.generate().stream()
                    .collect(Collectors.groupingBy(tree -> List.of(tree.x() >> 4, tree.z() >> 4), Collectors.counting())).values());
            assertTrue(part + ": " + perChunk, perChunk.size() > 4);
        }
    }

    @Test
    public void everyListMirrorsHalfOfItsObjects() {
        // What hangs is turned at random as well, which this tree can not tell from a mirror image.
        for (IslandPart part : EnumSet.complementOf(EnumSet.of(IslandPart.BOTTOM))) {
            World world = new World();
            part.add(world, tree(1).setMirror(ObjectMirror.RANDOM).setRotation(IrisObjectRotation.of(0, 0, 0)));

            Set<Integer> sides = world.generate().stream().map(Placed::leaning).collect(Collectors.toSet());
            assertEquals(part.name(), Set.of(-1, 1), sides);
        }
    }

    @Test
    public void theShrinkFactorMakesRecipesSmaller() {
        World world = new World();
        world.target.setProceduralObjects(recipes(tree(1)));
        world.entry.setObjectShrinkFactor(0.5D);

        List<Placed> placed = world.generate();
        assertEquals(CHUNKS, placed.size());
        for (Placed tree : placed) {
            assertEquals(TRUNK / 2, tree.highest() - tree.lowest() + 1);
            assertEquals(BASE_Y + THICKNESS, tree.lowest());
        }
    }

    @Test
    public void aLeaningTreeStandsOnItsFootNotOnItsCrown() {
        IrisObject leaning = new IrisObject(5, 9, 1);
        leaning.setLoadKey(TREE);
        for (int y = 0; y < 9; y++) {
            leaning.setUnsigned(y < 3 ? 0 : 3, y, 0, World.state("minecraft:oak_log", true));
        }
        for (IslandPart part : List.of(IslandPart.INHERITED_RECIPES, IslandPart.BOTTOM)) {
            World world = new World();
            world.objects.put(TREE, leaning);
            part.add(world, tree(1));
            world.generate();

            for (List<int[]> blocks : world.markers.values()) {
                IntSummaryStatistics heights = blocks.stream().mapToInt(block -> block[1]).summaryStatistics();
                assertEquals(part.name(), part == IslandPart.BOTTOM ? BASE_Y - 1 : BASE_Y + THICKNESS, part == IslandPart.BOTTOM ? heights.getMax() : heights.getMin());
            }
            assertFalse(part.name(), world.markers.isEmpty());
        }
    }

    @Test
    public void aPlacementDoesNotMoveWithTheOnesBeforeIt() {
        World alone = new World();
        alone.entry.setExtraObjects(new KList<>(tree(0.5)));
        World behind = new World();
        behind.target.setProceduralObjects(recipes(tree(0.5).setPlace(new KList<>(ROCK))));
        behind.entry.setExtraObjects(new KList<>(tree(0.5)));

        assertEquals(alone.generate(), behind.generate().stream().filter(placed -> placed.key().equals(TREE)).toList());
    }

    @Test
    public void aSearchKnowsWhatTheIslandsHold() {
        World world = new World();
        world.target.setProceduralObjects(recipes(tree(0.3), tree(1).setSeparation(50).setPlace(new KList<>("procedural/ring"))));
        world.entry.setExtraObjects(new KList<>(tree(0.2).setPlace(new KList<>(ROCK))));
        world.entry.setFloatingObjects(new KList<>(tree(0.1).setPlace(new KList<>("procedural/cloud"))));
        world.entry.setBottomObjectMode(OverrideMode.MERGE).setBottomObjectOverrides(new KList<>(tree(0.4).setPlace(new KList<>("procedural/root"))));

        List<Placed> placed = world.generate();
        assertEquals(Set.of(TREE, ROCK, "procedural/ring", "procedural/cloud", "procedural/root"), keys(placed));
        Map<List<Integer>, Set<String>> guessed = world.guess();
        for (int x = -HALF; x < HALF; x++) {
            for (int z = -HALF; z < HALF; z++) {
                int chunkX = x;
                int chunkZ = z;
                assertEquals(x + "," + z, keys(placed.stream().filter(tree -> tree.x() >> 4 == chunkX && tree.z() >> 4 == chunkZ).toList()),
                        guessed.get(List.of(x, z)));
            }
        }
    }

    @Test
    public void adriftObjectsKeepTheirOwnHeight() {
        World world = new World();
        world.entry.setFloatingObjects(new KList<>(tree(1).setTranslate(new IrisObjectTranslate().setY(180))));

        List<Placed> placed = world.generate();
        assertFalse(placed.isEmpty());
        assertEquals(Set.of(180), placed.stream().map(Placed::lowest).collect(Collectors.toSet()));
    }

    private static Set<String> keys(Collection<Placed> placed) {
        return placed.stream().map(Placed::key).collect(Collectors.toSet());
    }

    private static IrisProceduralObjects recipes(IrisObjectPlacement... placements) {
        return new IrisProceduralObjects().setRecipes(new KList<>(placements));
    }

    private static IrisObjectPlacement tree(double chance) {
        return new IrisObjectPlacement().setPlace(new KList<>(TREE)).setChance(chance);
    }

    /** Every place an island takes its objects from. */
    private enum IslandPart {
        INHERITED_OBJECTS((world, placement) -> world.target.setObjects(new KList<>(placement))),
        INHERITED_RECIPES((world, placement) -> world.target.setProceduralObjects(recipes(placement))),
        TOP((world, placement) -> world.entry.setTopObjectMode(OverrideMode.REPLACE).setTopObjectOverrides(new KList<>(placement))),
        BOTTOM((world, placement) -> world.entry.setBottomObjectMode(OverrideMode.REPLACE).setBottomObjectOverrides(new KList<>(placement))),
        EXTRA((world, placement) -> world.entry.setExtraObjects(new KList<>(placement))),
        FLOATING((world, placement) -> world.entry.setFloatingObjects(new KList<>(placement)));

        private final BiConsumer<World, IrisObjectPlacement> adding;

        IslandPart(BiConsumer<World, IrisObjectPlacement> adding) {
            this.adding = adding;
        }

        private void add(World world, IrisObjectPlacement placement) {
            adding.accept(world, placement);
        }
    }

    /** @param leaning the side of the trunk its leaf is on */
    private record Placed(String key, int x, int z, int lowest, int highest, int leaning) {
        private static Placed of(String marker, List<int[]> blocks) {
            Map<Integer, List<int[]>> columns = blocks.stream().collect(Collectors.groupingBy(block -> block[0]));
            List<int[]> trunk = columns.values().stream().reduce((a, b) -> a.size() >= b.size() ? a : b).orElseThrow();
            int x = trunk.getFirst()[0];
            int leaning = columns.keySet().stream().mapToInt(other -> other - x).sum();
            return new Placed(marker.substring(0, marker.indexOf('@')), x, trunk.getFirst()[2],
                    trunk.stream().mapToInt(block -> block[1]).min().orElseThrow(),
                    trunk.stream().mapToInt(block -> block[1]).max().orElseThrow(), leaning);
        }
    }

    /** One island without an end, 100 to 109 high, which takes its objects from the target biome. */
    private static final class World {
        private final IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes().setBiome("target");
        private final IrisBiome islands = new IrisBiome().setFloatingChildBiomes(new KList<>(entry));
        private final IrisBiome target = new IrisBiome();
        private final Map<String, IrisObject> objects = new HashMap<>();
        private final Map<String, List<int[]>> markers = new LinkedHashMap<>();
        private final Map<IrisFloatingChildBiomes, FloatingIslandSample> samples = new IdentityHashMap<>();
        private final ObjectPassPlacer plan = stub(ObjectPassPlacer.class);
        private final ChunkContext context = stub(ChunkContext.class);
        private final MantleFloatingObjectComponent component;
        private BiFunction<Integer, Integer, IrisFloatingChildBiomes> entryAt = (x, z) -> entry;

        @SuppressWarnings("unchecked")
        private World() {
            islands.setLoadKey("islands");
            target.setLoadKey("target");
            IrisData data = MockPackData.stubOnly();
            when(data.getCompatReport()).thenReturn(stub(PackCompatReport.class));
            when(data.loadObject(anyString(), any(RNG.class))).thenAnswer(call -> object(call.getArgument(0)));
            ResourceLoader<IrisObject> objectLoader = stub(ResourceLoader.class);
            when(objectLoader.load(anyString())).thenAnswer(call -> object(call.getArgument(0)));
            when(data.getObjectLoader()).thenReturn(objectLoader);
            ResourceLoader<IrisBiome> biomeLoader = stub(ResourceLoader.class);
            when(biomeLoader.load("target")).thenReturn(target);
            when(data.getBiomeLoader()).thenReturn(biomeLoader);
            IrisDimension dimension = stub(IrisDimension.class);
            when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(islands));
            when(dimension.getAllObjectScaleFactor()).thenReturn(1D);

            ProceduralStream<IrisBiome> biomes = stub(ProceduralStream.class);
            when(biomes.get(anyDouble(), anyDouble())).thenReturn(islands);
            IrisComplex complex = stub(IrisComplex.class);
            when(complex.getData()).thenReturn(data);
            when(complex.getTrueBiomeStream()).thenReturn(biomes);
            when(complex.hasFloatingIslands(anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewDiscreteContentAt(anyInt(), anyInt())).thenReturn(true);
            when(complex.getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> WaterRole.NONE,
                    Interpolated.of(value -> 0D, value -> WaterRole.NONE)));

            Engine engine = stub(Engine.class);
            EngineMantle engineMantle = stub(EngineMantle.class);
            when(engine.getDimension()).thenReturn(dimension);
            when(engine.getComplex()).thenReturn(complex);
            when(engine.getHeight()).thenReturn(256);
            when(engine.getSeedManager()).thenReturn(stub(SeedManager.class));
            when(engine.getMantle()).thenReturn(engineMantle);
            when(engine.getData()).thenReturn(data);
            when(engine.getPackRuntime()).thenReturn(PackRuntime.forEngine(engine, data));
            when(engineMantle.getEngine()).thenReturn(engine);
            when(engineMantle.getData()).thenReturn(data);
            when(engineMantle.getComplex()).thenReturn(complex);

            when(context.getComplex()).thenReturn(complex);
            when(context.getFloatingIslandBoundarySampler()).thenReturn(new FloatingIslandBoundarySampler((x, z) -> islands));
            when(plan.getEngine()).thenReturn(engine);
            when(plan.getHighest(anyInt(), anyInt(), any())).thenReturn(GROUND);
            when(plan.getHighest(anyInt(), anyInt(), any(), anyBoolean())).thenReturn(GROUND);
            when(plan.isSolid(anyInt(), anyInt(), anyInt())).thenAnswer(call -> call.<Integer>getArgument(1) <= GROUND);
            when(plan.isSurfaceSolid(anyInt(), anyInt(), anyInt())).thenAnswer(call -> call.<Integer>getArgument(1) <= GROUND);
            doAnswer(call -> {
                if (call.getArgument(3) instanceof String marker) {
                    markers.computeIfAbsent(marker, key -> new ArrayList<>())
                            .add(new int[]{call.getArgument(0), call.getArgument(1), call.getArgument(2)});
                }
                return null;
            }).when(plan).setData(anyInt(), anyInt(), anyInt(), any());
            component = new MantleFloatingObjectComponent(engineMantle);
        }

        /** Called too often to keep a record of the calls. */
        private static <T> T stub(Class<T> type) {
            return mock(type, withSettings().stubOnly());
        }

        private static FloatingIslandSample sample(IrisFloatingChildBiomes entry) {
            boolean[] mask = new boolean[THICKNESS];
            Arrays.fill(mask, true);
            return FloatingIslandSamples.of(entry, BASE_Y, mask);
        }

        /** A trunk with one leaf at its foot, east of it. */
        private IrisObject object(String key) {
            return objects.computeIfAbsent(key, name -> {
                IrisObject object = new IrisObject(3, TRUNK, 3);
                object.setLoadKey(name);
                for (int y = 0; y < TRUNK; y++) {
                    object.setUnsigned(1, y, 1, state("minecraft:oak_log", true));
                }
                object.setUnsigned(2, 0, 1, state("minecraft:oak_leaves", false));
                return object;
            });
        }

        private static NativeBlockState state(String key, boolean solid) {
            NativeBlockState state = stub(NativeBlockState.class);
            when(state.key()).thenReturn(key);
            when(state.materialKey()).thenReturn(key);
            when(state.isSolid()).thenReturn(solid);
            return state;
        }

        private List<Placed> generate() {
            forEachChunk((x, z) -> component.generateOrigin(plan, x, z, context));
            return markers.entrySet().stream().map(marker -> Placed.of(marker.getKey(), marker.getValue())).toList();
        }

        private Map<List<Integer>, Set<String>> guess() {
            Map<List<Integer>, Set<String>> guessed = new HashMap<>();
            forEachChunk((x, z) -> guessed.put(List.of(x, z), component.guess(x, z)));
            return guessed;
        }

        private void forEachChunk(BiConsumer<Integer, Integer> action) {
            component.getRadius();
            for (IrisFloatingChildBiomes each : islands.getFloatingChildBiomes()) {
                samples.put(each, sample(each));
            }
            try (MockedStatic<FloatingIslandSample> sampling = mockStatic(FloatingIslandSample.class, withSettings().stubOnly())) {
                sampling.when(() -> FloatingIslandSample.sample(any(), anyInt(), anyInt(), anyInt(), anyLong(), any(PackRuntime.class), any()))
                        .thenAnswer(call -> samples.get(entryAt.apply(call.getArgument(1), call.getArgument(2))));
                for (int x = -HALF; x < HALF; x++) {
                    for (int z = -HALF; z < HALF; z++) {
                        action.accept(x, z);
                    }
                }
            }
        }
    }
}
