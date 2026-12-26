package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.studio.render.IrisRenderer;
import art.arcane.iris.testsupport.LandScene;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.world.history.GenerationFindCatalog;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class LandBiomeSearchTest {
    private static final String OCEAN = "minecraft:ocean";
    private static final String PLAINS = "minecraft:plains";
    private static final int SEA_X = SampleLand.SEA_X + 8;

    @ClassRule
    public static final PlatformBinding PLATFORM = LandScene.platform();

    private final LandScene scene = new LandScene((x, z) -> 0);

    @Before
    @SuppressWarnings("unchecked")
    public void bindLoaders() {
        ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class);
        when(scene.data.getBiomeLoader()).thenReturn(biomes);
        when(scene.engine.getAllBiomes()).thenReturn(new KList<>(scene.irisBiome));
        scene.irisBiome.setColor("#123456");
    }

    @Test
    public void biomesOfTheLandAreFoundWhereTheyAre() {
        HintedLocator.SearchPlan plan = HintedLocator.biomePlan(scene.engine, OCEAN);
        assertTrue(plan.isPossible());
        assertTrue(plan.getCoarse().test(SEA_X, 40));
        assertFalse(plan.getCoarse().test(50, 40));
        assertFalse(plan.getCoarse().test(-50, 40));
        assertTrue(HintedLocator.biomePlan(scene.engine, PLAINS).getCoarse().test(50, 40));
    }

    @Test
    public void aSearchSkipsLandForBiomesOfThePack() {
        assertTrue(BiomeSearchFilter.of(scene.engine, Set.of(OCEAN)).column(SEA_X, 40).admits(300));
        assertFalse(BiomeSearchFilter.of(scene.engine, Set.of("field")).column(SEA_X, 40).admits(300));
    }

    @Test
    public void theSearchListHasTheBiomesOfThePackAndOfTheLand() {
        List<String> keys = GenerationFindCatalog.biomes(scene.engine).stream().map(IrisBiome::getLoadKey).toList();
        assertEquals(Set.of("field", PLAINS, OCEAN), Set.copyOf(keys));
        assertEquals(3, keys.size());
    }

    @Test
    public void mapsShowTheBiomesOfTheLand() {
        BufferedImage map = new IrisRenderer(scene.engine).render(-8D, 40D, 128D, 32);
        assertEquals(0xFF123456, map.getRGB(1, 0));
        assertNotEquals(0xFF123456, map.getRGB(10, 0));
        assertNotEquals("sea and plains", map.getRGB(10, 0), map.getRGB(30, 0));
    }
}
