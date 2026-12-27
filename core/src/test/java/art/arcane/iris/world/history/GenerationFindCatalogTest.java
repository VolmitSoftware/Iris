package art.arcane.iris.world.history;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.locator.BiomeLocator;
import art.arcane.iris.generation.locator.Locator;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;
import org.junit.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GenerationFindCatalogTest {
    @Test
    public void retainedCaveRolesSelectCaveSearchWithoutActiveDefinitions() throws Exception {
        Fixture fixture = new Fixture();
        when(fixture.engine.getDimension().getCarving()).thenReturn(new KList<>());
        when(fixture.engine.getDimension().getSubterrainFeatures()).thenReturn(new KList<>());
        doAnswer(invocation -> {
            GenerationSemanticIndex.RecordConsumer consumer = invocation.getArgument(0);
            consumer.accept(ChunkGenerationSemantics.builder(0, 0, 1L)
                    .addCaveBiome("old-cave").addCaveBiome("shared")
                    .addSurfaceBiome("old-surface").addSurfaceBiome("shared").seal().build());
            consumer.accept(ChunkGenerationSemantics.builder(1, 0, 1L).addCaveBiome("unsealed").build());
            consumer.accept(ChunkGenerationSemantics.builder(2, 0, 2L).addCaveBiome("current").seal().build());
            return null;
        }).when(fixture.history).forEachRecordedSemantic(any());
        assertTrue(GenerationFindCatalog.hasRetainedCaveBiome(fixture.engine, "OLD-CAVE"));
        assertFalse(GenerationFindCatalog.hasRetainedSurfaceBiome(fixture.engine, "old-cave"));
        assertTrue(BiomeLocator.forBiome(fixture.engine, "old-cave", -30) instanceof BiomeLocator);
        assertFalse(BiomeLocator.forBiome(fixture.engine, "old-surface", -30) instanceof BiomeLocator);
        assertFalse(GenerationFindCatalog.hasRetainedCaveBiome(fixture.engine, "unsealed"));
        assertFalse(GenerationFindCatalog.hasRetainedCaveBiome(fixture.engine, "current"));
        IrisBiome shared = new IrisBiome();
        shared.setLoadKey("shared");
        when(fixture.engine.getSurfaceBiome(8, 8)).thenReturn(shared);
        Locator<IrisBiome> locator = BiomeLocator.forBiome(fixture.engine, "shared", -30);
        assertTrue(locator.matches(fixture.engine, new Position2(0, 0)));
        verify(fixture.history, never()).packRoot(anyLong());
    }

    @Test
    public void findsRecordedNamesWithoutLoadingArchivedPacksOrRuntimes() throws Exception {
        Fixture fixture = new Fixture();
        assertEquals("meadow", GenerationFindCatalog.biome(fixture.engine, "MEADOW").getLoadKey());
        assertEquals("old-region", GenerationFindCatalog.region(fixture.engine, "old-region").getLoadKey());
        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "/OLD-TREE.iob"));
        assertTrue(GenerationFindCatalog.hasRetainedStructurePlacement(fixture.engine, "old-house"));
        assertTrue(GenerationFindCatalog.objectKeys(fixture.engine).contains("new-tree"));
        assertFalse(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "unplaced"));
        assertNull(GenerationFindCatalog.biome(fixture.engine, "unrecorded"));
        verify(fixture.history, times(1)).forEachRecordedSemantic(any());
        verify(fixture.history, never()).packRoot(anyLong());
        verify(fixture.engine, never()).getActiveGenerationRuntimeBinding();
    }

    @Test
    public void aRecipeIsFoundByItsPoolAndByOneOfItsVariants() throws Exception {
        Fixture fixture = new Fixture();
        IrisRegion region = mock(IrisRegion.class);
        when(region.getLoadKey()).thenReturn("redwoods");
        when(region.getAllBiomeIds(any(), any())).thenReturn(new KSet<>());
        when(region.placements()).thenReturn(List.of(new IrisObjectPlacement().setPlace(new KList<>("procedural/trees/redwood"))));
        IrisDimension dimension = fixture.engine.getDimension();
        when(dimension.getAllRegions(fixture.engine)).thenReturn(new KList<>(region));
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        when(fixture.engine.hasObjectPlacement(any())).thenCallRealMethod();

        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/trees/redwood"));
        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/trees/redwood#3"));
        assertFalse(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/trees/sequoia"));
    }

    @Test
    public void whatOnlyIslandsOrTheDimensionAboveHoldIsFoundToo() throws Exception {
        Fixture fixture = new Fixture();
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey("plains");
        biome.getFloatingChildBiomes().add(new IrisFloatingChildBiomes()
                .setExtraObjects(new KList<>(new IrisObjectPlacement().setPlace(new KList<>("procedural/trees/oak")))));
        IrisRegion region = mock(IrisRegion.class);
        when(region.getLoadKey()).thenReturn("temperate");
        KSet<String> biomes = new KSet<>();
        biomes.add("plains");
        when(region.getAllBiomeIds(any(), any())).thenReturn(biomes);
        IrisDimension dimension = fixture.engine.getDimension();
        when(dimension.getAllRegions(fixture.engine)).thenReturn(new KList<>(region));
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(biome));
        when(dimension.isUpperDimensionObjects()).thenReturn(true);
        UpperDimensionContext upper = mock(UpperDimensionContext.class);
        when(upper.objectHosts()).thenReturn(List.of(new IrisBiome().setObjects(new KList<>(new IrisObjectPlacement().setPlace(new KList<>("trees/elm"))))));
        when(fixture.engine.getUpperContext()).thenReturn(upper);
        when(fixture.engine.hasObjectPlacement(any())).thenCallRealMethod();

        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/trees/oak#1"));
        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "trees/elm"));
        assertFalse(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "trees/oak"));
    }

    @Test
    public void recordedVariantsAnswerForTheirPool() throws Exception {
        Fixture fixture = new Fixture();
        doAnswer(invocation -> {
            GenerationSemanticIndex.RecordConsumer consumer = invocation.getArgument(0);
            consumer.accept(ChunkGenerationSemantics.builder(0, 0, 1L).addObject("procedural/ruins/arch#4").seal().build());
            return null;
        }).when(fixture.history).forEachRecordedSemantic(any());

        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/ruins/arch"));
        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/ruins/arch#4"));
        assertFalse(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "procedural/ruins/arch#5"));
    }

    @Test
    public void retainedPackKeysKeepCaseAndDistinctCaseVariants() throws Exception {
        Fixture fixture = new Fixture();
        doAnswer(invocation -> {
            GenerationSemanticIndex.RecordConsumer consumer = invocation.getArgument(0);
            consumer.accept(ChunkGenerationSemantics.builder(0, 0, 1L)
                    .addSurfaceBiome("mountain/Cute_Cliffs+")
                    .addSurfaceBiome("mountain/cute_cliffs+")
                    .addRegion("Regions/Highlands")
                    .addObject("trees/mixed/AmySmol10")
                    .addObject("trees/mixed/amysmol10")
                    .addStructure("Structures/Tower+", 8, 70, 8)
                    .seal().build());
            return null;
        }).when(fixture.history).forEachRecordedSemantic(any());

        assertEquals("mountain/Cute_Cliffs+",
                GenerationFindCatalog.biome(fixture.engine, "mountain/Cute_Cliffs+").getLoadKey());
        assertEquals("mountain/cute_cliffs+",
                GenerationFindCatalog.biome(fixture.engine, "mountain/cute_cliffs+").getLoadKey());
        assertEquals(2, GenerationFindCatalog.biomes(fixture.engine).size());
        assertEquals("Regions/Highlands",
                GenerationFindCatalog.region(fixture.engine, "Regions/Highlands").getLoadKey());
        assertTrue(GenerationFindCatalog.objectKeys(fixture.engine).contains("trees/mixed/AmySmol10"));
        assertTrue(GenerationFindCatalog.objectKeys(fixture.engine).contains("trees/mixed/amysmol10"));
        assertTrue(GenerationFindCatalog.hasObjectPlacement(fixture.engine, "trees/mixed/AmySmol10"));
        assertTrue(GenerationFindCatalog.retainedStructureKeys(fixture.engine).contains("Structures/Tower+"));
    }

    @Test
    public void activeDefinitionsWinRecordedKeyCollisions() throws Exception {
        Fixture fixture = new Fixture();
        IrisBiome active = new IrisBiome().setName("New Meadow");
        active.setLoadKey("meadow");
        when(fixture.engine.getAllBiomes()).thenReturn(new KList<>(active));
        assertSame(active, GenerationFindCatalog.biome(fixture.engine, "meadow"));
        assertEquals(1, GenerationFindCatalog.biomes(fixture.engine).size());
    }

    @Test
    public void doesNotTreatUnsealedOrCurrentClaimsAsHistoricalDefinitions() throws Exception {
        Fixture fixture = new Fixture();
        doAnswer(invocation -> {
            GenerationSemanticIndex.RecordConsumer consumer = invocation.getArgument(0);
            consumer.accept(ChunkGenerationSemantics.builder(0, 0, 1L).addSurfaceBiome("unsealed").build());
            consumer.accept(ChunkGenerationSemantics.builder(1, 0, 2L).addSurfaceBiome("current").seal().build());
            return null;
        }).when(fixture.history).forEachRecordedSemantic(any());
        assertNull(GenerationFindCatalog.biome(fixture.engine, "unsealed"));
        assertNull(GenerationFindCatalog.biome(fixture.engine, "current"));
    }

    @Test
    public void reportsUnreadableRecordedSemantics() throws Exception {
        Fixture fixture = new Fixture();
        IOException failure = new IOException("unreadable semantic index");
        doThrow(failure).when(fixture.history).forEachRecordedSemantic(any());
        assertSame(failure, assertThrows(UncheckedIOException.class,
                () -> GenerationFindCatalog.biomes(fixture.engine)).getCause());
    }

    private static final class Fixture {
        private final IrisEngine engine = mock(IrisEngine.class);
        private final GenerationHistory history = mock(GenerationHistory.class);

        @SuppressWarnings("unchecked")
        private Fixture() throws IOException {
            GenerationHistoryRuntimeRouter router = mock(GenerationHistoryRuntimeRouter.class);
            GenerationManifest manifest = mock(GenerationManifest.class);
            GenerationActivation active = mock(GenerationActivation.class);
            when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(router));
            when(router.history()).thenReturn(history);
            when(history.manifest()).thenReturn(manifest);
            when(manifest.activeActivation()).thenReturn(active);
            when(active.activationId()).thenReturn(2L);
            IrisData data = mock(IrisData.class);
            ResourceLoader<IrisObject> objects = mock(ResourceLoader.class);
            when(engine.getData()).thenReturn(data);
            when(data.getObjectLoader()).thenReturn(objects);
            when(objects.getPossibleKeys()).thenReturn(new String[]{"new-tree"});
            IrisDimension dimension = mock(IrisDimension.class);
            when(engine.getDimension()).thenReturn(dimension);
            when(engine.getAllBiomes()).thenReturn(new KList<>());
            when(dimension.getAllRegions(engine)).thenReturn(new KList<IrisRegion>());
            doAnswer(invocation -> {
                GenerationSemanticIndex.RecordConsumer consumer = invocation.getArgument(0);
                consumer.accept(ChunkGenerationSemantics.builder(0, 0, 1L).addSurfaceBiome("meadow")
                        .addRegion("old-region").addObject("old-tree").addStructure("old-house", 8, 70, 8)
                        .seal().build());
                return null;
            }).when(history).forEachRecordedSemantic(any());
        }
    }
}
