package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.procedural.PooledVariant;
import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectReachesTest {
    private final Set<String> baked = ConcurrentHashMap.newKeySet();

    @Test
    public void onlyRecipesThatMayGetMoreChunksAwayAreBaked() {
        Pools pools = new Pools();
        pools.put("procedural/small", variant("small", 9, 5));
        pools.put("procedural/wide", variant("wide", 90, 57));
        pools.put("procedural/loose", variant("loose", 67, 11));
        pools.put("procedural/less", variant("less", 61, 61));

        PlacementReach reach = pools.reaches(biome(place("procedural/small", "procedural/less")), biome(place("procedural/wide"), place("procedural/loose"))).dimension();

        assertEquals("the others reach at most two chunks away as well", 30, reach.horizontal());
        assertEquals(Set.of("loose", "wide"), baked);
    }

    @Test
    public void aRecipeThatCanNotBeBakedLeavesTheOthersMeasured() {
        Pools pools = new Pools();
        pools.put("procedural/broken", TestVariants.broken());
        pools.put("procedural/wide", variant("wide", 41, 41));

        assertEquals(20, pools.reaches(biome(place("procedural/broken", "procedural/wide"))).dimension().horizontal());
    }

    @Test
    public void theDimensionAboveCountsWithItsSurfaceRecipes() {
        Pools pools = new Pools();
        pools.put("procedural/wide", variant("wide", 41, 41));
        pools.put("procedural/crystal", variant("crystal", 61, 61));
        IrisBiome biome = biome(place("procedural/wide"), place("procedural/crystal").setCarvingSupport(CarvingMode.CARVING_ONLY));

        assertEquals(pools.reaches(new IrisBiome().setObjects(new KList<>(place("procedural/wide")))).upperDimension(), pools.reaches(biome).upperDimension());
        assertTrue(pools.reaches(biome).upperDimension().horizontal() >= 20);
    }

    @Test
    public void aBiomeCountsWithWhatItPlacesWhereItIsAndNothingIsBaked() {
        Pools pools = new Pools();
        pools.put("procedural/oak", variant("oak", 61, 45));
        pools.put("procedural/crystal", variant("crystal", 21, 21));
        pools.put("procedural/moss", variant("moss", 11, 11));
        IrisBiome biome = new IrisBiome().setObjects(new KList<>(List.of(place("procedural/oak"),
                place("procedural/crystal").setCarvingSupport(CarvingMode.CARVING_ONLY))));
        IrisRegion region = new IrisRegion().setProceduralObjects(biome(place("procedural/moss")).getProceduralObjects());
        ObjectReaches reaches = pools.reaches(biome);

        assertEquals(30, reaches.surface(biome));
        assertEquals(10, reaches.cave(biome));
        assertEquals(5, reaches.of(region));
        assertEquals(0, reaches.surface(new IrisBiome()));
        assertEquals(Set.of(), baked);
    }

    /** The old rule: bake everything and take the farthest. */
    @Test
    public void theReachIsThatOfTheFarthestObjectOfAll() {
        Random random = new Random(5L);
        int all = 0;
        int measured = 0;
        for (int run = 0; run < 300; run++) {
            Pools pools = new Pools();
            Map<String, List<VariantSize>> sizes = new LinkedHashMap<>();
            for (int recipe = 0; recipe < 1 + random.nextInt(12); recipe++) {
                String key = "procedural/recipe-" + recipe;
                List<VariantSize> real = new ArrayList<>();
                List<PooledVariant> variants = new ArrayList<>();
                for (int index = 0; index < 1 + random.nextInt(5); index++) {
                    VariantSize size = TestVariants.size(1 + random.nextInt(60), 1 + random.nextInt(60), 1 + random.nextInt(60), random.nextBoolean());
                    String name = key + "#" + index;
                    real.add(size);
                    variants.add(TestVariants.of(TestVariants.size(size.width() + random.nextInt(12), size.height() + random.nextInt(12),
                            size.depth() + random.nextInt(12), size.shaped()), bakes(name, size)));
                    all++;
                }
                sizes.put(key, real);
                pools.put(key, variants.toArray(PooledVariant[]::new));
            }
            List<IrisObjectPlacement> placements = new ArrayList<>();
            for (int count = 0; count < 1 + random.nextInt(4); count++) {
                placements.add(placement(random, new ArrayList<>(sizes.keySet())));
            }
            PlacementReach farthest = PlacementReach.NONE;
            for (IrisObjectPlacement placement : placements) {
                for (String key : placement.getPlace()) {
                    for (VariantSize size : sizes.get(key)) {
                        farthest = farthest.union(PlacementReach.of(PlacementReach.Extent.of(size, size.shaped()).scaled(placement.getMaximumScale(pools.dimension)), placement));
                    }
                }
            }
            baked.clear();
            IrisBiome biome = biome(placements.toArray(IrisObjectPlacement[]::new));
            PlacementReach found = pools.reaches(biome).dimension();
            assertEquals("run " + run, farthest.chunks(), found.chunks());
            assertTrue("run " + run + ": " + found + " is less than " + farthest, found.union(farthest).equals(found));
            assertTrue("run " + run, pools.reaches().surface(biome) >= farthest.horizontal());
            measured += baked.size();
        }
        assertTrue(measured + " of " + all + " baked", measured * 2 < all);
    }

    private static IrisObjectPlacement placement(Random random, List<String> keys) {
        IrisObjectPlacement placement = place(keys.stream().filter(key -> random.nextInt(3) > 0).toArray(String[]::new));
        if (random.nextBoolean()) {
            placement.setRotation(IrisObjectRotation.of(random.nextInt(4) * 45, random.nextInt(360), random.nextInt(3) * 90));
        }
        if (random.nextBoolean()) {
            placement.setTranslate(new IrisObjectTranslate().setX(random.nextInt(9) - 4).setY(random.nextInt(9) - 4).setZ(random.nextInt(9) - 4));
        }
        if (random.nextInt(3) == 0) {
            placement.setScale(new IrisObjectScale().setSize(0.5D + random.nextInt(8) / 4D));
        }
        return placement;
    }

    private PooledVariant variant(String name, int largest, int width) {
        return TestVariants.of(TestVariants.size(largest, 5, 5, false), bakes(name, TestVariants.size(width, 5, 5, false)));
    }

    private Supplier<VariantSize> bakes(String name, VariantSize size) {
        return () -> {
            baked.add(name);
            return size;
        };
    }

    private static IrisBiome biome(IrisObjectPlacement... placements) {
        return new IrisBiome().setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(List.of(placements))));
    }

    private static IrisObjectPlacement place(String... recipes) {
        return new IrisObjectPlacement().setPlace(new KList<>(List.of(recipes))).setRotation(IrisObjectRotation.of(0, 0, 0))
                .setCarvingSupport(CarvingMode.SURFACE_ONLY);
    }

    /** A pack whose recipes have these variants. */
    private static final class Pools {
        private final IrisData data = mock(IrisData.class);
        private final IrisDimension dimension = mock(IrisDimension.class);

        private Pools() {
            when(dimension.getAllRegions(any(DataProvider.class))).thenReturn(new KList<>());
            when(dimension.getAllObjectScaleFactor()).thenReturn(1D);
        }

        private void put(String key, PooledVariant... variants) {
            when(data.pooledVariants(key)).thenReturn(List.of(variants));
        }

        private ObjectReaches reaches(IrisBiome... biomes) {
            when(dimension.getReachableBiomes(any(DataProvider.class))).thenReturn(new KList<>(List.of(biomes)));
            return new ObjectReaches(mock(Engine.class), dimension, () -> data);
        }
    }
}
