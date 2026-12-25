package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackCustomBiomeValidatorTest {
    @Rule
    public TemporaryFolder pack = new TemporaryFolder();

    @Test
    public void namesTheFilesAndTheDerivativesThatShareAnId() throws Exception {
        write("frozen/pines", "\"derivative\":\"snowy_taiga\"", "{\"id\":\"winter\",\"skyColor\":\"#ffffff\"}");
        write("frozen/tundra", "\"derivative\":\"plains\",\"vanillaDerivative\":\"minecraft:dark_forest\"", "{\"id\":\"Winter\",\"skyColor\":\"#FFFFFF\"}");

        assertEquals(List.of("The custom biome id 'winter' stands for different biomes in biomes/frozen/pines.json and biomes/frozen/tundra.json:"
                + " derivative (minecraft:snowy_taiga, minecraft:dark_forest). A server can use the settings of one file for all of them."
                + " Give different settings different ids in customDerivitives."), validate());
    }

    @Test
    public void namesEverySettingThatDiffersOnce() throws Exception {
        write("a", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"temperature\":0.5,\"spawns\":[{\"type\":\"minecraft:pig\"}]}");
        write("b", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"humidity\":0.9,\"grassColor\":\"#00ff00\"}");
        write("c", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"humidity\":0.9,\"grassColor\":\"#00ff00\"}");

        List<String> warnings = validate();

        assertEquals(1, warnings.size());
        assertTrue(warnings.getFirst(), warnings.getFirst().contains("biomes/a.json, biomes/b.json and biomes/c.json:"
                + " temperature (0.5, 0.8), humidity (0.4, 0.9), spawns, grassColor (not set, #00ff00)."));
    }

    @Test
    public void equalEntriesMayShareAnId() throws Exception {
        write("a", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"temperature\":0.8,\"spawns\":[]}");
        write("b", "\"derivative\":\"minecraft:plains\"", "{\"id\":\"meadow\"}");
        write("c", "\"derivative\":\"desert\"", "{\"id\":\"dunes\"}");

        assertEquals(List.of(), validate());
    }

    @Test
    public void entriesOfOneBiomeCountToo() throws Exception {
        write("a", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"skyColor\":\"#000000\"},{\"id\":\"meadow\",\"skyColor\":\"#ffffff\"}");

        assertTrue(validate().getFirst(), validate().getFirst().contains("different biomes in biomes/a.json: skyColor (#000000, #ffffff)."));
    }

    @Test
    public void leavesBrokenEntriesToTheOtherChecks() throws Exception {
        write("a", "\"derivative\":\"plains\"", "{\"id\":\"meadow\",\"temperature\":\"warm\"},\"meadow\",{\"id\":\"\"},{}");
        write("b", "\"derivative\":\"plains\"", "{\"id\":\"meadow\"},{\"id\":\"\",\"temperature\":1}");
        Files.writeString(pack.getRoot().toPath().resolve("biomes/broken.json"), "{");

        assertEquals(List.of(), validate());
    }

    private List<String> validate() {
        return PackCustomBiomeValidator.validate(pack.getRoot());
    }

    private void write(String biome, String settings, String entries) throws IOException {
        Path file = pack.getRoot().toPath().resolve("biomes/" + biome + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{" + settings + ",\"customDerivitives\":[" + entries + "]}");
    }
}
