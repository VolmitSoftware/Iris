package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Before;
import org.junit.Test;

import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
public class StructurePlacementScopeStartsAtTest {
    private static final long SEED = 1337L;
    private static final Predicate<IrisStructurePlacement> ANY = placement -> true;

    private final IrisBiome desert = new IrisBiome();
    private final IrisBiome beach = new IrisBiome();
    private final KList<IrisBiome> possible = new KList<>(desert, beach);
    private final IrisBiome moss = new IrisBiome();
    private final IrisRegion hot = new IrisRegion();
    private final IrisRegion cold = new IrisRegion();
    private final KList<IrisStructurePlacement> ofDimension = new KList<>();
    private final ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
    private final ProceduralStream<IrisBiome> caves = mock(ProceduralStream.class);
    private final ProceduralStream<IrisRegion> regions = mock(ProceduralStream.class);
    private final Engine engine = mock(Engine.class);

    @Before
    public void setUp() {
        SeedManager seeds = mock(SeedManager.class);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.possibleTrueBiomes(anyInt(), anyInt())).thenReturn(possible);
        IrisDimension dimension = mock(IrisDimension.class);
        when(seeds.getMantle()).thenReturn(SEED);
        when(engine.getSeedManager()).thenReturn(seeds);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(dimension);
        IrisData data = MockPackData.stubOnly();
        when(data.load(eq(IrisStructure.class), anyString(), anyBoolean())).thenReturn(new IrisStructure());
        when(engine.getData()).thenReturn(data);
        when(dimension.getAllRegions(any())).thenReturn(new KList<>(hot, cold));
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(desert, beach, moss));
        when(complex.naturalSurfaceBiome(anyInt(), anyInt())).thenReturn(desert);
        when(engine.getAllBiomes()).thenReturn(new KList<>(desert, beach, moss));
        when(dimension.getStructures()).thenReturn(ofDimension);
        when(complex.getTrueBiomeStream()).thenReturn(biomes);
        when(complex.getCaveBiomeStream()).thenReturn(caves);
        when(complex.getRegionStream()).thenReturn(regions);
        when(regions.get(anyDouble(), anyDouble())).thenReturn(hot);
        when(biomes.get(anyDouble(), anyDouble())).thenReturn(desert);
        when(caves.get(anyDouble(), anyDouble())).thenReturn(moss);
    }

    @Test
    public void agreesWithTheGridAndTheNearestScopeInEveryChunk() {
        desert.getStructures().add(spread("hamlets", 5, "hamlet/desert"));
        hot.getStructures().add(spread("hamlets", 5, "hamlet/plains"));
        hot.getStructures().add(spread("towns", 7, "town/plains"));
        ofDimension.add(spread("ruins", 6, "ruin"));
        int starts = 0;
        for (int x = -20; x <= 20; x++) {
            for (int z = -20; z <= 20; z++) {
                int chunkX = x;
                int chunkZ = z;
                KList<IrisStructurePlacement> expected = StructurePlacementScope.placementsAt(engine, x, z);
                expected.removeIf(placement -> !StructurePlacementGrid.startsInChunk(placement, chunkX, chunkZ, SEED));
                assertEquals(expected, StructurePlacementScope.startsAt(engine, x, z, ANY));
                starts += expected.size();
            }
        }
        assertTrue(starts > 60);
    }

    @Test
    public void agreesWithTheGridForTheCaveBiomeToo() {
        IrisStructurePlacement vaults = spread("vaults", 5, "vault").setAnchor(IrisStructureAnchorMode.HEIGHT_BAND);
        moss.getStructures().add(vaults);
        moss.getStructures().add(spread("huts", 5, "hut"));
        hot.getStructures().add(spread("towns", 7, "town/plains"));
        int starts = 0;
        for (int x = -20; x <= 20; x++) {
            for (int z = -20; z <= 20; z++) {
                boolean expected = StructurePlacementGrid.startsInChunk(vaults, x, z, SEED);
                assertEquals(expected, StructurePlacementScope.startsAt(engine, x, z, ANY).contains(vaults));
                assertEquals(expected, StructurePlacementScope.mayStartAt(engine, x, z, vaults::equals));
                assertFalse(StructurePlacementScope.mayStartAt(engine, x, z, placement -> placement.getStructures().contains("hut")));
                starts += expected ? 1 : 0;
            }
        }
        assertTrue(starts > 60);
        verify(biomes, never()).get(anyDouble(), anyDouble());
    }

    @Test
    public void leavesTheCaveBiomeAloneWhereNoBiomePlacesAnythingUnderground() {
        desert.getStructures().add(everywhere("camp"));
        moss.getStructures().add(everywhere("hut"));

        assertEquals(1, StructurePlacementScope.startsAt(engine, 3, 4, ANY).size());

        verify(caves, never()).get(anyDouble(), anyDouble());
    }

    @Test
    public void looksAtNothingWhereNoPlacementHasAStart() {
        IrisStructurePlacement town = spread("towns", 9, "town/plains");
        hot.getStructures().add(town);
        desert.getStructures().add(spread("towns", 9, "town/desert"));
        int x = 0;
        while (StructurePlacementGrid.startsInChunk(town, x, 0, SEED)) {
            x++;
        }

        assertEquals(new KList<>(), StructurePlacementScope.startsAt(engine, x, 0, ANY));

        verify(biomes, never()).get(anyDouble(), anyDouble());
        verify(regions, never()).get(anyDouble(), anyDouble());
    }

    @Test
    public void leavesTheBiomeAloneWhereTheRegionPlacesNothingWanted() {
        IrisStructurePlacement town = everywhere("town/plains");
        cold.getStructures().add(town);
        hot.getStructures().add(everywhere("town/desert"));
        desert.getStructures().add(everywhere("camp"));

        assertEquals(new KList<>(), StructurePlacementScope.startsAt(engine, 3, 4, placement -> placement.getStructures().contains("town/plains")));

        verify(biomes, never()).get(anyDouble(), anyDouble());
    }

    @Test
    public void aNearerPlacementOfTheSameGridStillHidesTheWantedOne() {
        hot.getStructures().add(everywhere("town/plains").setPlacementId("towns"));
        desert.getStructures().add(everywhere("town/desert").setPlacementId("towns"));

        assertEquals(new KList<>(), StructurePlacementScope.startsAt(engine, 3, 4, placement -> placement.getStructures().contains("town/plains")));
        assertEquals(1, StructurePlacementScope.startsAt(engine, 3, 4, placement -> placement.getStructures().contains("town/desert")).size());
    }

    @Test
    public void asksForTheRiversOnlyWhereTheyDecide() {
        IrisStructurePlacement town = everywhere("town/plains").setPlacementId("towns");
        hot.getStructures().add(town);
        desert.getStructures().add(everywhere("town/desert").setPlacementId("towns"));

        StructurePlacementScope.startsAt(engine, 3, 4, ANY);
        verify(biomes).get(anyDouble(), anyDouble());

        possible.remove(desert);
        assertEquals(new KList<>(town), StructurePlacementScope.startsAt(engine, 3, 4, ANY));
        assertFalse(StructurePlacementScope.mayStartAt(engine, 3, 4, placement -> placement.getStructures().contains("town/desert")));
        assertTrue(StructurePlacementScope.startsAt(engine, 3, 4, placement -> placement.getStructures().contains("town/desert")).isEmpty());
        verify(biomes).get(anyDouble(), anyDouble());
    }

    @Test
    public void theQuickTestNeverMissesAStart() {
        desert.getStructures().add(spread("hamlets", 5, "hamlet/desert"));
        hot.getStructures().add(spread("towns", 7, "town/plains"));
        ofDimension.add(spread("ruins", 6, "ruin"));
        for (String wanted : new String[]{"hamlet/desert", "town/plains", "ruin"}) {
            Predicate<IrisStructurePlacement> placesIt = placement -> placement.getStructures().contains(wanted);
            int possible = 0;
            for (int x = -20; x <= 20; x++) {
                for (int z = -20; z <= 20; z++) {
                    boolean mayStart = StructurePlacementScope.mayStartAt(engine, x, z, placesIt);
                    assertTrue(mayStart || StructurePlacementScope.startsAt(engine, x, z, placesIt).isEmpty());
                    possible += mayStart ? 1 : 0;
                }
            }
            assertTrue(possible > 20 && possible < 800);
        }
    }

    @Test
    public void nativePlacementsAreNotSearchedWhereAPackHasNone() {
        hot.getStructures().add(everywhere("town/plains"));
        desert.getStructures().add(everywhere("camp"));

        assertEquals(new KList<>(), StructurePlacementScope.startsAt(engine, 3, 4, IrisStructurePlacement::hasNativeStructures));
        verify(regions, never()).get(anyDouble(), anyDouble());
        verify(biomes, never()).get(anyDouble(), anyDouble());
    }

    @Test
    public void aNativePlacementOfTheDimensionIsFound() {
        IrisStructurePlacement city = new IrisStructurePlacement().setDistribution(StructureDistribution.DENSITY).setDensity(1D);
        city.getNativeStructures().add(new IrisNativeStructure().setStructure("minecraft:ancient_city"));
        ofDimension.add(city);
        hot.getStructures().add(everywhere("town/plains"));

        assertEquals(new KList<>(city), StructurePlacementScope.startsAt(engine, 3, 4, IrisStructurePlacement::hasNativeStructures));
    }

    private static IrisStructurePlacement spread(String id, int spacing, String structure) {
        IrisStructurePlacement placement = new IrisStructurePlacement().setPlacementId(id)
                .setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(spacing).setSeparation(0);
        placement.getStructures().add(structure);
        return placement;
    }

    private static IrisStructurePlacement everywhere(String structure) {
        IrisStructurePlacement placement = new IrisStructurePlacement().setDistribution(StructureDistribution.DENSITY).setDensity(1D);
        placement.getStructures().add(structure);
        return placement;
    }
}
