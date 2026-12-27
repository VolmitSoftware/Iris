package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The placements of {@code proceduralObjects.recipes} follow the same rules as those of {@code objects}. */
public class RecipePlacementTest {
    private static final String TREE = "procedural/tree";
    private static final int HALF = 12;
    private static final int CHUNKS = 4 * HALF * HALF;

    private IrisSettings previousSettings;

    @Before
    public void bindSettings() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @After
    public void restoreSettings() {
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void separatedRecipesOfABiomeStandApart() {
        World world = new World();
        world.biome.setProceduralObjects(recipes(tree(1).setSeparation(40)));

        assertApart(world.generate(), 40);
    }

    @Test
    public void separatedRecipesOfARegionStandApart() {
        World world = new World();
        world.region.setProceduralObjects(recipes(tree(1).setSeparation(40)));

        assertApart(world.generate(), 40);
    }

    @Test
    public void separatedRecipesOfACaveBiomeStandApart() {
        World world = new World();
        world.caveBiome.setProceduralObjects(recipes(cave(tree(1).setSeparation(40))));

        assertApart(world.generate(), 40);
    }

    @Test
    public void separatedRecipesOfARegionStandApartInCaves() {
        World world = new World();
        world.region.setProceduralObjects(recipes(cave(tree(1).setSeparation(40))));

        assertApart(world.generate(), 40);
    }

    @Test
    public void separatedObjectsStandApartInCaves() {
        World world = new World();
        world.caveBiome.setObjects(new KList<>(cave(tree(1).setSeparation(40))));

        assertApart(world.generate(), 40);
    }

    @Test
    public void anObjectAndARecipeOfTheSameThingKeepTheirDistance() {
        World world = new World();
        world.biome.setObjects(new KList<>(tree(0.3).setSeparation(40)));
        world.region.setProceduralObjects(recipes(tree(0.3).setSeparation(40)));

        assertApart(world.generate(), 40);
    }

    @Test
    public void chanceNoiseThinsRecipesOutOnTheSurfaceAndInCaves() {
        World surface = new World();
        surface.biome.setProceduralObjects(recipes(tree(1).setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC))));
        World caves = new World();
        caves.caveBiome.setProceduralObjects(recipes(cave(tree(1).setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC)))));

        for (World world : List.of(surface, caves)) {
            int placed = world.generate().size();
            assertTrue(placed + " of " + CHUNKS, placed > CHUNKS / 5 && placed < CHUNKS * 4 / 5);
        }
    }

    @Test
    public void theDensityOfARecipeVariesWithItsNoise() {
        World world = new World();
        IrisObjectPlacement placement = tree(1);
        placement.setDensityStyle(new IrisStyledRange(1, 9, new IrisGeneratorStyle(NoiseStyle.STATIC)));
        world.biome.setProceduralObjects(recipes(placement));

        Set<Long> perChunk = new HashSet<>(world.generate().stream()
                .collect(Collectors.groupingBy(spot -> List.of(spot.x() >> 4, spot.z() >> 4), Collectors.counting())).values());
        assertTrue(perChunk.toString(), perChunk.size() > 4);
    }

    @Test
    public void aRecipeForAnywhereStandsOnTheSurfaceAndInCaves() {
        World world = new World();
        IrisObjectPlacement placement = tree(1);
        placement.setCarvingSupport(CarvingMode.ANYWHERE);
        world.biome.setProceduralObjects(recipes(placement));

        List<Spot> spots = world.generate();
        assertTrue(spots.stream().anyMatch(Spot::inCave));
        assertTrue(spots.stream().anyMatch(spot -> !spot.inCave()));
    }

    @Test
    public void aSearchKnowsWhereARecipeStands() {
        World world = new World();
        world.biome.setObjects(new KList<>(tree(0.5).setPlace(new KList<>("rocks/one"))));
        world.biome.setProceduralObjects(recipes(tree(0.2), tree(0.1).setPlace(new KList<>("procedural/rock")), tree(1).setSeparation(50).setPlace(new KList<>("procedural/ring"))));
        world.region.setProceduralObjects(recipes(tree(0.05)));
        world.caveBiome.setProceduralObjects(recipes(cave(tree(0.5))));
        world.region.setObjects(new KList<>(tree(0.3).setPlace(new KList<>("rocks/two"))));

        List<Spot> spots = world.generate();
        assertKnown(world, spots);
        assertEquals(Set.of("rocks/one", "rocks/two", TREE, "procedural/rock", "procedural/ring"),
                spots.stream().filter(spot -> !spot.inCave()).map(Spot::key).collect(Collectors.toSet()));
    }

    @Test
    public void theDimensionAbovePlacesItsRecipesByTheSameRules() {
        World world = new World();
        world.openUpperDimension();
        world.upperBiome.setProceduralObjects(recipes(tree(1).setSeparation(40)));
        world.upperRegion.setProceduralObjects(recipes(tree(1).setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC)).setPlace(new KList<>("procedural/rock"))));

        List<Spot> spots = world.generate();
        assertApart(spots.stream().filter(spot -> spot.key().equals(TREE)).toList(), 40);
        long rocks = spots.stream().filter(spot -> spot.key().equals("procedural/rock")).count();
        assertTrue(rocks + " of " + CHUNKS, rocks > CHUNKS / 5 && rocks < CHUNKS * 4 / 5);
        assertTrue(spots.stream().allMatch(Spot::above));
    }

    @Test
    public void aSearchKnowsWhatHangsFromTheDimensionAbove() {
        World world = new World();
        world.openUpperDimension();
        world.biome.setProceduralObjects(recipes(tree(0.3)));
        world.upperBiome.setObjects(new KList<>(tree(0.2).setPlace(new KList<>("rocks/one"))));
        world.upperBiome.setProceduralObjects(recipes(tree(0.2).setPlace(new KList<>("procedural/rock"))));
        world.upperRegion.setProceduralObjects(recipes(tree(1).setSeparation(50).setPlace(new KList<>("procedural/ring"))));

        assertKnown(world, world.generate());
    }

    private static void assertKnown(World world, List<Spot> spots) {
        for (int x = -HALF; x < HALF; x++) {
            for (int z = -HALF; z < HALF; z++) {
                int chunkX = x;
                int chunkZ = z;
                Set<String> placed = spots.stream().filter(spot -> !spot.inCave() && spot.x() >> 4 == chunkX && spot.z() >> 4 == chunkZ)
                        .map(Spot::key).collect(Collectors.toSet());
                assertEquals(x + "," + z, placed, world.component.guess(x, z));
            }
        }
    }

    @Test
    public void twoPlacementsOfTheSameObjectsDoNotShareTheirSpots() {
        World world = new World();
        world.biome.setProceduralObjects(recipes(tree(1), tree(1)));

        List<Spot> spots = world.generate();
        assertEquals(2 * CHUNKS, spots.size());
        assertTrue(new HashSet<>(spots).size() > 2 * CHUNKS - 20);
    }

    private static void assertApart(List<Spot> spots, int blocks) {
        assertTrue(spots.size() + " spots", spots.size() > 10);
        for (Spot spot : spots) {
            for (Spot other : spots) {
                assertFalse(spot + " and " + other, spot != other && Math.hypot(spot.x() - other.x(), spot.z() - other.z()) < blocks);
            }
        }
    }

    private static IrisProceduralObjects recipes(IrisObjectPlacement... placements) {
        return new IrisProceduralObjects().setRecipes(new KList<>(placements));
    }

    private static IrisObjectPlacement tree(double chance) {
        return new IrisObjectPlacement().setPlace(new KList<>(TREE)).setChance(chance);
    }

    private static IrisObjectPlacement cave(IrisObjectPlacement placement) {
        return placement.setCarvingSupport(CarvingMode.CARVING_ONLY);
    }

    private record Spot(String key, int x, int z, int y) {
        private boolean inCave() {
            return y == 24;
        }

        private boolean above() {
            return y == 200;
        }
    }

    /** One biome on the surface over one in the caves, which are open from 20 to 27 everywhere. */
    private static final class World {
        private final IrisBiome biome = new IrisBiome();
        private final IrisBiome caveBiome = new IrisBiome();
        private final IrisRegion region = new IrisRegion();
        private final IrisBiome upperBiome = new IrisBiome();
        private final IrisRegion upperRegion = new IrisRegion();
        private final IrisDimension dimension = stub(IrisDimension.class);
        private final Engine engine = stub(Engine.class);
        private final IrisData data = stub(IrisData.class);
        private final ObjectPassPlacer placer = stub(ObjectPassPlacer.class);
        private final ChunkContext context = stub(ChunkContext.class);
        private final List<Spot> spots = new ArrayList<>();
        private final Map<String, IrisObject> objects = new HashMap<>();
        private final MantleObjectComponent component;

        @SuppressWarnings("unchecked")
        private World() {
            biome.setLoadKey("surface");
            caveBiome.setLoadKey("cave");
            region.setLoadKey("region");
            when(data.getCompatReport()).thenReturn(stub(PackCompatReport.class));
            when(data.loadObject(anyString(), any(RNG.class))).thenAnswer(call -> object(call.getArgument(0)));
            when(data.loadObject(anyString(), anyInt(), any(RNG.class))).thenAnswer(call -> object(call.getArgument(0)));
            when(data.drawnKey(anyString(), any(RNG.class))).thenAnswer(call -> call.getArgument(0));
            ResourceLoader<IrisObject> loader = stub(ResourceLoader.class);
            when(loader.load(anyString())).thenAnswer(call -> object(call.getArgument(0)));
            when(data.getObjectLoader()).thenReturn(loader);

            when(dimension.getAllRegions(any())).thenReturn(new KList<>());
            when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
            when(dimension.getCaveBindings()).thenReturn(CaveHost.Bindings.EMPTY);
            when(dimension.getAllObjectScaleFactor()).thenReturn(1D);
            IrisComplex complex = stub(IrisComplex.class);
            when(engine.getSeedManager()).thenReturn(stub(SeedManager.class));
            when(engine.getDimension()).thenReturn(dimension);
            when(engine.getCaveBiome(anyInt(), anyInt())).thenReturn(caveBiome);
            when(engine.getHeight()).thenReturn(256);
            when(engine.getComplex()).thenReturn(complex);
            when(engine.getData()).thenReturn(data);
            when(engine.getPackRuntime()).thenReturn(PackRuntime.standalone(null));
            EngineMantle engineMantle = stub(EngineMantle.class);
            when(engineMantle.getEngine()).thenReturn(engine);
            when(engineMantle.getData()).thenReturn(data);
            when(engineMantle.getComplex()).thenReturn(complex);
            when(engineMantle.trueHeight(anyInt(), anyInt())).thenReturn(120);

            ProceduralStream<IrisRegion> regions = stub(ProceduralStream.class);
            when(regions.get(anyDouble(), anyDouble())).thenReturn(region);
            ProceduralStream<IrisBiome> biomes = stub(ProceduralStream.class);
            when(biomes.get(anyDouble(), anyDouble())).thenReturn(biome);
            ProceduralStream<Integer> heights = stub(ProceduralStream.class);
            when(heights.get(anyDouble(), anyDouble())).thenReturn(64);
            when(complex.getData()).thenReturn(data);
            when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
            when(complex.getRegionStream()).thenReturn(regions);
            when(complex.getTrueBiomeStream()).thenReturn(biomes);
            when(complex.getRoundedHeighteightStream()).thenReturn(heights);
            when(context.getComplex()).thenReturn(complex);

            when(placer.getEngine()).thenReturn(engine);
            when(placer.getCarvedColumn(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
                byte[] column = new byte[call.<Integer>getArgument(2)];
                Arrays.fill(column, 20, 28, (byte) 1);
                return column;
            });
            when(placer.isCarved(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
                int y = call.getArgument(1);
                return y >= 20 && y < 28;
            });
            when(placer.getDataIfPresent(anyInt(), anyInt(), anyInt(), eq(MatterCavern.class)))
                    .thenReturn(new MatterCavern(true, "", (byte) 0));
            component = new MantleObjectComponent(engineMantle);
        }

        /** Hangs another dimension over this one, 200 blocks up. */
        private void openUpperDimension() {
            upperBiome.setLoadKey("above");
            upperRegion.setLoadKey("above");
            UpperDimensionContext upper = stub(UpperDimensionContext.class);
            when(upper.getDimension()).thenReturn(dimension);
            when(upper.getData()).thenReturn(data);
            when(upper.getUpperBiome(anyInt(), anyInt())).thenReturn(upperBiome);
            when(upper.getUpperRegion(anyInt(), anyInt())).thenReturn(upperRegion);
            when(upper.getEffectiveSurfaceY(anyInt(), anyInt())).thenReturn(201);
            when(engine.getUpperContext()).thenReturn(upper);
            when(dimension.isUpperDimensionObjects()).thenReturn(true);
        }

        /** Called too often to keep a record of the calls. */
        private static <T> T stub(Class<T> type) {
            return mock(type, withSettings().stubOnly());
        }

        private IrisObject object(String key) {
            IrisObject known = objects.get(key);
            if (known != null) {
                return known;
            }
            IrisObject object = stub(IrisObject.class);
            objects.put(key, object);
            when(object.getLoadKey()).thenReturn(key);
            when(object.getW()).thenReturn(1);
            when(object.getH()).thenReturn(1);
            when(object.getD()).thenReturn(1);
            doAnswer(call -> {
                spots.add(new Spot(key, call.getArgument(0), call.getArgument(1), 64));
                call.<RNG>getArgument(4).nextLong();
                return 64;
            }).when(object).place(anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class), any(RNG.class), any(), any(), any());
            doAnswer(call -> {
                spots.add(new Spot(key, call.getArgument(0), call.getArgument(2), 200));
                return 200;
            }).when(object).placeOverhead(anyInt(), anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class), any(RNG.class), any(), any());
            doAnswer(call -> {
                spots.add(new Spot(key, call.getArgument(0), call.getArgument(2), 24));
                return 24;
            }).when(object).place(anyInt(), anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class), any(RNG.class), any(), any(), any());
            doAnswer(call -> {
                spots.add(new Spot(key, call.getArgument(0), call.getArgument(2), 24));
                return 24;
            }).when(object).placeOnFloor(anyInt(), anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class), any(RNG.class), any(), any());
            return object;
        }

        private List<Spot> generate() {
            for (int x = -HALF; x < HALF; x++) {
                for (int z = -HALF; z < HALF; z++) {
                    component.generateOrigin(placer, x, z, context);
                }
            }
            return spots;
        }
    }
}
