package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class PackReachValidatorTest {
    @Rule
    public TemporaryFolder pack = new TemporaryFolder();

    @Test
    public void reportsOnlyBiomesAndCavesNoDimensionLeadsTo() throws Exception {
        write("dimensions/world.json", "{\"regions\":[\"plains\"],\"hydrologyPolicy\":\"snippet/hydrology/shores\"}");
        write("snippet/hydrology/shores.json", "{\"shoreBiomes\":[\"shore\"]}");
        write("regions/plains.json", "{\"caveBiomes\":[{\"biome\":\"carving/moss\",\"weight\":2}],\"caves\":[\"halls\"]}");
        write("biomes/shore.json", "{}");
        write("biomes/carving/moss.json", "{\"children\":[\"carving/lantern\"]}");
        write("biomes/carving/lantern.json", "{\"caves\":[\"lantern\"]}");
        write("biomes/carving/lost.json", "{\"caves\":[\"lost\"],\"children\":[\"carving/lost-child\"]}");
        write("biomes/carving/lost-child.json", "{}");
        write("caves/halls.json", "{}");
        write("caves/lantern.json", "{}");
        write("caves/lost.json", "{}");

        List<String> files = PackReachValidator.validate(pack.getRoot()).stream().map(warning -> warning.split(" ")[0]).toList();

        assertEquals(List.of("biomes/carving/lost.json", "biomes/carving/lost-child.json", "caves/lost.json"), files);
    }

    @Test
    public void reportsSurfaceStructuresOfABiomeThatLiesOnlyInCaves() throws Exception {
        String structures = "\"structures\":[{\"structures\":[\"vault\"],\"anchor\":\"HEIGHT_BAND\"},{\"structures\":[\"hut\"]}]";
        write("dimensions/world.json", "{\"regions\":[\"plains\"]}");
        write("regions/plains.json", "{\"caveBiomes\":[\"moss\",\"both\"],\"landBiomes\":[\"meadow\"]}");
        write("biomes/moss.json", "{" + structures + ",\"children\":[\"deep\",\"empty\"]}");
        write("biomes/deep.json", "{" + structures + "}");
        write("biomes/both.json", "{" + structures + "}");
        write("biomes/empty.json", "{}");
        write("biomes/meadow.json", "{" + structures + ",\"children\":[\"both\"]}");

        assertEquals(List.of(
                "biomes/deep.json lies only in caves, where structures[1] never starts. Set its anchor to HEIGHT_BAND.",
                "biomes/moss.json lies only in caves, where structures[1] never starts. Set its anchor to HEIGHT_BAND."
        ), PackReachValidator.validate(pack.getRoot()));
    }

    private void write(String path, String json) throws IOException {
        Path file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }
}
