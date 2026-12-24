package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.Engine;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StructurePlacementScopeTest {
    @Test
    public void scopeIndexIsHeldOnlyUntilTheEngineInvalidatesIt() {
        Engine liveEngine = engineWithoutStructures();
        Engine closedEngine = engineWithoutStructures();
        when(closedEngine.isClosed()).thenReturn(true);

        StructurePlacementScope.placementsAt(liveEngine, 0, 0);
        StructurePlacementScope.placementsAt(closedEngine, 0, 0);

        assertTrue(StructurePlacementScope.isIndexed(liveEngine));
        assertFalse(StructurePlacementScope.isIndexed(closedEngine));
        StructurePlacementScope.invalidate(liveEngine);
        assertFalse(StructurePlacementScope.isIndexed(liveEngine));
    }

    private static Engine engineWithoutStructures() {
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        return engine;
    }

    @Test
    public void caveBiomeContributesOnlyCaveAnchoredPlacements() {
        IrisStructurePlacement surfacePlacement = new IrisStructurePlacement();
        IrisStructurePlacement cavePlacement = new IrisStructurePlacement()
                .setAnchor(IrisStructureAnchorMode.CAVE_FLOOR);
        IrisStructurePlacement invalidCaveScopePlacement = new IrisStructurePlacement()
                .setAnchor(IrisStructureAnchorMode.SURFACE);
        IrisStructurePlacement regionPlacement = new IrisStructurePlacement();
        IrisStructurePlacement dimensionPlacement = new IrisStructurePlacement();

        IrisBiome surfaceBiome = new IrisBiome();
        surfaceBiome.getStructures().add(surfacePlacement);
        IrisBiome caveBiome = new IrisBiome();
        caveBiome.getStructures().add(cavePlacement);
        caveBiome.getStructures().add(invalidCaveScopePlacement);
        IrisRegion region = new IrisRegion();
        region.getStructures().add(regionPlacement);
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        IrisComplex complex = engine.getComplex();
        IrisDimension dimension = mock(IrisDimension.class);
        KList<IrisStructurePlacement> dimensionStructures = new KList<>();
        dimensionStructures.add(dimensionPlacement);
        dimensionStructures.add(cavePlacement);
        KList<IrisRegion> allRegions = new KList<>();
        allRegions.add(region);
        KList<IrisBiome> allBiomes = new KList<>();
        allBiomes.add(surfaceBiome);
        allBiomes.add(caveBiome);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(allBiomes);
        when(dimension.getStructures()).thenReturn(dimensionStructures);
        when(dimension.getAllRegions(engine)).thenReturn(allRegions);
        when(complex.getTrueBiomeStream().get(8, 8)).thenReturn(surfaceBiome);
        when(complex.getCaveBiomeStream().get(8, 8)).thenReturn(caveBiome);
        when(complex.getRegionStream().get(8, 8)).thenReturn(region);

        KList<IrisStructurePlacement> placements = StructurePlacementScope.placementsAt(engine, 0, 0);

        assertEquals(4, placements.size());
        assertTrue(placements.contains(surfacePlacement));
        assertTrue(placements.contains(cavePlacement));
        assertTrue(placements.contains(regionPlacement));
        assertTrue(placements.contains(dimensionPlacement));
        assertFalse(placements.contains(invalidCaveScopePlacement));
    }

    @Test
    public void theNearestScopeDecidesWhatASharedGridPlaces() {
        IrisStructurePlacement ofBiome = shared("hamlet/desert");
        IrisStructurePlacement ofRegion = shared("hamlet/plains");
        IrisStructurePlacement otherOfRegion = new IrisStructurePlacement().setPlacementId("ruins");
        IrisStructurePlacement ofDimension = shared("hamlet/any");
        IrisBiome desert = new IrisBiome();
        desert.getStructures().add(ofBiome);
        IrisRegion region = new IrisRegion();
        region.getStructures().add(ofRegion);
        region.getStructures().add(otherOfRegion);
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        IrisComplex complex = engine.getComplex();
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(new KList<>(desert));
        when(dimension.getStructures()).thenReturn(new KList<>(ofDimension));
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>(region));
        when(complex.getTrueBiomeStream().get(8, 8)).thenReturn(desert);
        when(complex.getTrueBiomeStream().get(24, 8)).thenReturn(new IrisBiome());
        when(complex.getRegionStream().get(8, 8)).thenReturn(region);
        when(complex.getRegionStream().get(24, 8)).thenReturn(region);

        assertEquals(new KList<>(ofBiome, otherOfRegion), StructurePlacementScope.placementsAt(engine, 0, 0));
        assertEquals(new KList<>(ofRegion, otherOfRegion), StructurePlacementScope.placementsAt(engine, 1, 0));
    }

    @Test
    public void landSuitsAStructureThatIsPlacedThere() {
        IrisBiome desert = new IrisBiome().setInferredType(InferredType.LAND);
        desert.getStructures().add(shared("hamlet/desert"));
        IrisBiome plains = new IrisBiome().setInferredType(InferredType.LAND);
        IrisBiome beach = new IrisBiome().setInferredType(InferredType.SHORE);
        IrisRegion hot = new IrisRegion();
        hot.getStructures().add(shared("hamlet/savanna"));
        IrisRegion cold = new IrisRegion();
        cold.getStructures().add(shared("hamlet/frozen"));
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        IrisComplex complex = engine.getComplex();
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(new KList<>(desert, plains, beach));
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>(hot, cold));
        IrisBiome[] biomes = {desert, plains, beach, plains};
        ProceduralStream<IrisBiome> surface = ProceduralStream.of((x, z) -> biomes[x.intValue()], Interpolated.of(biome -> 0D, value -> null));
        ProceduralStream<IrisBiome> land = ProceduralStream.of((x, z) -> desert, Interpolated.of(biome -> 0D, value -> null));
        ProceduralStream<IrisRegion> regions = ProceduralStream.of((x, z) -> x < 3 ? hot : cold, Interpolated.of(region -> 0D, value -> null));
        when(complex.getTrueBiomeStream()).thenReturn(surface);
        when(complex.getLandBiomeStream()).thenReturn(land);
        when(complex.getRegionStream()).thenReturn(regions);

        assertTrue(StructurePlacementScope.suits(engine, "hamlet/desert", 0, 0));
        assertFalse(StructurePlacementScope.suits(engine, "hamlet/savanna", 0, 0));
        assertTrue(StructurePlacementScope.suits(engine, "hamlet/savanna", 1, 0));
        assertTrue("the shore belongs to the land behind it", StructurePlacementScope.suits(engine, "hamlet/desert", 2, 0));
        assertFalse(StructurePlacementScope.suits(engine, "hamlet/savanna", 3, 0));

        when(complex.getBaseBiomeStream()).thenReturn(land);
        assertTrue("before a river washed the desert away", StructurePlacementScope.suitsWithoutRivers(engine, "hamlet/desert", 1, 0));
        assertFalse(StructurePlacementScope.suitsWithoutRivers(engine, "hamlet/savanna", 1, 0));
    }

    private static IrisStructurePlacement shared(String structure) {
        IrisStructurePlacement placement = new IrisStructurePlacement().setPlacementId("hamlets");
        placement.getStructures().add(structure);
        return placement;
    }

    @Test
    public void dimensionOnlyPlacementsDoNotResolveRiverInclusiveBiomeScopes() {
        IrisStructurePlacement dimensionPlacement = new IrisStructurePlacement();
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        IrisComplex complex = engine.getComplex();
        IrisDimension dimension = mock(IrisDimension.class);
        KList<IrisStructurePlacement> dimensionStructures = new KList<>();
        dimensionStructures.add(dimensionPlacement);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        when(dimension.getStructures()).thenReturn(dimensionStructures);
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());

        KList<IrisStructurePlacement> placements = StructurePlacementScope.placementsAt(engine, 0, 0);

        assertEquals(1, placements.size());
        assertTrue(placements.contains(dimensionPlacement));
        verify(complex.getTrueBiomeStream(), never()).get(8, 8);
        verify(complex.getCaveBiomeStream(), never()).get(8, 8);
        verify(complex.getRegionStream(), never()).get(8, 8);
    }
}
