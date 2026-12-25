package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.render.RenderType;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.Gson;
import org.junit.Test;

import java.awt.Color;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RelabelTest {
    @Test
    public void aBiomeTakesOnTheNameAndColorOfItsEdit() {
        IrisBiome biome = new IrisBiome().setName("Hills").setColor("#ff0000");
        assertEquals(Color.RED, biome.getColor(null, RenderType.BIOME));

        biome.relabel(new IrisBiome().setName("Peaks").setColor("#0000ff").setRarity(7), PackRuntime.standalone(null));

        assertEquals("Peaks", biome.getName());
        assertEquals(Color.BLUE, biome.getColor(null, RenderType.BIOME));
        assertEquals(1, biome.getRarity());
    }

    @Test
    public void theLengthOfTheNewNameSeedsTheMinecraftBiomes() {
        PackRuntime runtime = PackRuntime.standalone(null);
        IrisBiome biome = new IrisBiome().setName("Hills");
        CNG before = runtime.biome(biome).biomeGenerator(1337L);

        biome.relabel(new IrisBiome().setName("Green hills"), runtime);

        CNG after = runtime.biome(biome).biomeGenerator(1337L);
        CNG fresh = PackRuntime.standalone(null).biome(new IrisBiome().setName("Green hills")).biomeGenerator(1337L);
        assertNotEquals(before.noise(128D, -64D), after.noise(128D, -64D), 0D);
        assertEquals(fresh.noise(128D, -64D), after.noise(128D, -64D), 0D);
    }

    @Test
    public void aBiomeThatIsLandAndShoreTakesThemOnTwice() {
        IrisBiome land = new IrisBiome().setName("Hills").setColor("#ff0000");
        IrisData data = mock(IrisData.class);
        when(data.getGson()).thenReturn(new Gson());
        land.setLoader(data);
        land.setInferredType(InferredType.LAND);
        IrisBiome shore = land.withInferredType(InferredType.SHORE);
        assertNotSame(land, shore);
        assertEquals(Color.RED, shore.getColor(null, RenderType.BIOME));

        land.relabel(new IrisBiome().setName("Peaks").setColor("#0000ff"), PackRuntime.standalone(null));

        assertEquals("Peaks", shore.getName());
        assertEquals(Color.BLUE, shore.getColor(null, RenderType.BIOME));
    }

    @Test
    public void aRegionTakesOnTheNameAndColorOfItsEdit() {
        IrisRegion region = new IrisRegion().setName("Hills").setColor("#ff0000");
        assertEquals(Color.RED, region.getColor(null));

        region.relabel(new IrisRegion().setName("Peaks").setColor("#0000ff").setRarity(7));

        assertEquals("Peaks", region.getName());
        assertEquals(Color.BLUE, region.getColor(null));
        assertEquals(1, region.getRarity());
    }
}
