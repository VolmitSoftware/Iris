package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectReachesTest {
    @Test(timeout = 30000)
    public void theRecipesOfADimensionAreBakedSideBySideAndOnceEach() {
        CountDownLatch baking = new CountDownLatch(2);
        AtomicInteger bakes = new AtomicInteger();
        AtomicInteger together = new AtomicInteger();
        IrisData data = mock(IrisData.class);
        when(data.objectVariants(anyString())).thenAnswer(invocation -> {
            bakes.incrementAndGet();
            baking.countDown();
            if (baking.await(5, TimeUnit.SECONDS)) {
                together.incrementAndGet();
            }
            return List.of(new IrisObject(invocation.getArgument(0).equals("procedural/wide") ? 41 : 5, 5, 5));
        });

        PlacementReach reach = reaches(data, biome("procedural/wide", "procedural/small"), biome("procedural/small")).dimension(mock(Engine.class));

        assertEquals(2, bakes.get());
        assertEquals(2, together.get());
        assertTrue("" + reach, reach.horizontal() >= 20);
    }

    @Test(timeout = 30000)
    public void aRecipeThatCanNotBeBakedLeavesTheOthersMeasured() {
        IrisData data = mock(IrisData.class);
        when(data.objectVariants("procedural/broken")).thenThrow(new IllegalArgumentException("Stem radius too large"));
        when(data.objectVariants("procedural/wide")).thenReturn(List.of(new IrisObject(41, 5, 5)));

        PlacementReach reach = reaches(data, biome("procedural/broken", "procedural/wide")).dimension(mock(Engine.class));

        assertTrue("" + reach, reach.horizontal() >= 20);
    }

    private static ObjectReaches reaches(IrisData data, IrisBiome... biomes) {
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getAllRegions(any(DataProvider.class))).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any(DataProvider.class))).thenReturn(new KList<>(List.of(biomes)));
        when(dimension.getAllObjectScaleFactor()).thenReturn(1D);
        return new ObjectReaches(dimension, () -> data);
    }

    private static IrisBiome biome(String... recipes) {
        KList<IrisObjectPlacement> placements = new KList<>();
        for (String recipe : recipes) {
            placements.add(new IrisObjectPlacement().setPlace(new KList<>(List.of(recipe))));
        }
        return new IrisBiome().setProceduralObjects(new IrisProceduralObjects().setRecipes(placements));
    }
}
