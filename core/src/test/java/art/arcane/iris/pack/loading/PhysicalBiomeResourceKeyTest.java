package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins how the engine turns a biome key a pack wrote into the key of the biome the world is built with: trimmed,
 * lowercased, given the minecraft namespace when it has none, and swapped for the dimension's registered custom
 * biome when it names one.
 */
public class PhysicalBiomeResourceKeyTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File packFolder;
    private IrisData data;
    private IrisDimension dimension;
    private IrisBiomeCustom mire;

    @Before
    public void loadAPackWithOneCustomBiome() throws IOException {
        packFolder = temporaryFolder.newFolder("pack");
        data = IrisData.get(packFolder);
        mire = new IrisBiomeCustom().setId("Mire");
        IrisBiome marsh = new IrisBiome().setDerivative("minecraft:swamp").setCustomDerivitives(new KList<>(mire));
        dimension = mock(IrisDimension.class);
        when(dimension.getLoadKey()).thenReturn("Pack");
        when(dimension.getAllBiomes(any())).thenReturn(new KList<>(marsh));
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
    }

    @After
    public void closeThePack() {
        IrisData.getLoaded(packFolder).ifPresent(IrisData::close);
    }

    @Test
    public void packSpellingsMapToTheKeyTheWorldUses() {
        String mirePhysical = data.customBiomeResourceKey(dimension, mire);
        Map<String, String> picks = new LinkedHashMap<>();
        for (String spelling : new String[]{"plains", "minecraft:plains", "PLAINS", "Minecraft:Plains", " plains ",
                "minecraft:not_a_biome", "custom:plains", "pack:mire", "PACK:Mire", " pack:mire", "mire"}) {
            picks.put(spelling, data.physicalBiomeResourceKey(dimension, spelling));
        }

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("plains", "minecraft:plains");
        expected.put("minecraft:plains", "minecraft:plains");
        expected.put("PLAINS", "minecraft:plains");
        expected.put("Minecraft:Plains", "minecraft:plains");
        expected.put(" plains ", "minecraft:plains");
        expected.put("minecraft:not_a_biome", "minecraft:not_a_biome");
        expected.put("custom:plains", "custom:plains");
        expected.put("pack:mire", mirePhysical);
        expected.put("PACK:Mire", mirePhysical);
        expected.put(" pack:mire", mirePhysical);
        expected.put("mire", "minecraft:mire");
        assertEquals(expected, picks);
        assertNotEquals("pack:mire", mirePhysical);
    }

    @Test
    public void blankKeysPassThroughUntouched() {
        assertEquals(null, data.physicalBiomeResourceKey(dimension, null));
        assertEquals(" ", data.physicalBiomeResourceKey(dimension, " "));
    }
}
