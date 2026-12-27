package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.value.OverrideMode;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectLoot;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Which loot a container of a placed object gets, asked by the marker its block carries. */
@SuppressWarnings("unchecked")
public class PlacementLootResolutionTest {
    private final IrisRegion region = new IrisRegion();
    private final IrisBiome biome = new IrisBiome();
    private final ResourceLoader<IrisObject> objects = mock(ResourceLoader.class);
    private final IrisDimension dimension = mock(IrisDimension.class);
    private IrisData data;
    private Engine engine;

    @Before
    public void bind() {
        data = mock(IrisData.class);
        when(data.getObjectLoader()).thenReturn(objects);
        ProceduralStream<IrisRegion> regions = mock(ProceduralStream.class);
        when(regions.get(anyDouble(), anyDouble())).thenReturn(region);
        ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
        when(biomes.get(anyDouble(), anyDouble())).thenReturn(biome);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.getRegionStream()).thenReturn(regions);
        when(complex.getTrueBiomeStream()).thenReturn(biomes);
        engine = mock(Engine.class, CALLS_REAL_METHODS);
        doReturn(data).when(engine).getData();
        doReturn(complex).when(engine).getComplex();
        doReturn(dimension).when(engine).getDimension();
    }

    @Test
    public void everyKindOfProceduralKeyFindsItsPlacementWithoutABake() {
        IrisObjectPlacement pooled = placement("procedural/crypt");
        IrisObjectPlacement pinned = placement("procedural/tower#2");
        IrisObjectPlacement recipe = placement("procedural/hut");
        region.setObjects(new KList<>(pooled));
        biome.setObjects(new KList<>(pinned));
        IrisProceduralObjects recipes = new IrisProceduralObjects();
        recipes.setRecipes(new KList<>(recipe));
        biome.setProceduralObjects(recipes);

        assertSame("one variant of a pool", pooled, resolve("procedural/crypt#5@9").getPlacement());
        assertSame("a one-off bake", pooled, resolve("procedural/crypt@9").getPlacement());
        assertSame("a pinned variant", pinned, resolve("procedural/tower#2@9").getPlacement());
        assertSame("a recipe of the biome", recipe, resolve("procedural/hut#0@9").getPlacement());
        assertNull("another variant than the pinned one", resolve("procedural/tower#1@9").getPlacement());
        assertNull(resolve("procedural/crypt#5@9").getObject());
        assertEquals(9, resolve("procedural/crypt#5@9").getId());
        verify(objects, never()).load(anyString());
        verify(data, never()).loadObject(anyString(), any());
    }

    @Test
    public void whatStandsOnAnIslandOrHangsFromAboveFindsItsPlacement() {
        IrisObjectPlacement inherited = placement("procedural/hut");
        IrisObjectPlacement hanging = placement("procedural/crypt");
        IrisObjectPlacement above = placement("procedural/tower");
        ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class);
        when(biomes.load("forest")).thenReturn(new IrisBiome().setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(inherited))));
        when(data.getBiomeLoader()).thenReturn(biomes);
        biome.getFloatingChildBiomes().add(new IrisFloatingChildBiomes().setBiome("forest")
                .setBottomObjectMode(OverrideMode.REPLACE).setBottomObjectOverrides(new KList<>(hanging)));
        UpperDimensionContext upper = mock(UpperDimensionContext.class);
        when(upper.getUpperBiome(anyInt(), anyInt())).thenReturn(new IrisBiome().setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(above))));
        when(upper.getUpperRegion(anyInt(), anyInt())).thenReturn(new IrisRegion());
        doReturn(upper).when(engine).getUpperContext();
        when(dimension.isUpperDimensionObjects()).thenReturn(true);

        assertSame(inherited, resolve("procedural/hut#0@9").getPlacement());
        assertSame(hanging, resolve("procedural/crypt#0@9").getPlacement());
        assertSame(above, resolve("procedural/tower#0@9").getPlacement());
    }

    @Test
    public void aSavedObjectStillResolvesWithItsBlocks() {
        IrisObject oak = new IrisObject(1, 1, 1);
        when(objects.load("trees/oak")).thenReturn(oak);
        IrisObjectPlacement placement = placement("trees/oak");
        biome.setObjects(new KList<>(placement));

        PlacedObject placed = resolve("trees/oak@4");

        assertSame(placement, placed.getPlacement());
        assertSame(oak, placed.getObject());
    }

    @Test
    public void aStructureFillsItsProceduralPieces() {
        IrisStructure structure = new IrisStructure();
        structure.setLoot(new KList<>("town/common"));
        when(data.load(eq(IrisStructure.class), eq("town/north"), eq(false))).thenReturn(structure);

        IrisObjectPlacement placement = resolve(StructurePlacementMarker.encodeStructure("procedural/house#1", 3, "town/north")).getPlacement();

        assertEquals("town/common", placement.getLoot().getFirst().getName());
        assertFalse("the environment adds to it", placement.isOverrideGlobalLoot());
    }

    @Test
    public void aContainersOwnTableBeatsThePlacementAndTheStructure() {
        region.setObjects(new KList<>(placement("procedural/crypt")));
        IrisStructure structure = new IrisStructure();
        structure.setLoot(new KList<>("town/common"));
        when(data.load(eq(IrisStructure.class), eq("town/north"), eq(false))).thenReturn(structure);

        for (String marker : new String[]{"procedural/crypt#5@9", StructurePlacementMarker.encodeStructure("procedural/crypt#5", 9, "town/north")}) {
            IrisObjectPlacement own = resolve(StructurePlacementMarker.withLoot(marker, "procedural/crypt#5", "crypt/rare")).getPlacement();
            assertEquals(1, own.getLoot().size());
            assertEquals("crypt/rare", own.getLoot().getFirst().getName());
            assertTrue(own.getVanillaLoot().isEmpty());
            assertTrue("and the global tables", own.isOverrideGlobalLoot());

            IrisObjectPlacement game = resolve(StructurePlacementMarker.withLoot(marker, "procedural/crypt#5", "minecraft:chests/igloo_chest")).getPlacement();
            assertTrue(game.getLoot().isEmpty());
            assertEquals("minecraft:chests/igloo_chest", game.getVanillaLoot().getFirst().getName());
            assertTrue(game.isOverrideGlobalLoot());
        }
    }

    private PlacedObject resolve(String marker) {
        return engine.resolveObjectPlacementMarker(0, 0, marker);
    }

    private static IrisObjectPlacement placement(String key) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>(key));
        placement.getLoot().add(new IrisObjectLoot().setName("placement/common"));
        return placement;
    }
}
