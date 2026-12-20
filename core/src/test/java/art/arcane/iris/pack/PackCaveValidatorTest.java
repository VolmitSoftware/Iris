package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertTrue;

public class PackCaveValidatorTest {
    @Rule public TemporaryFolder root = new TemporaryFolder();

    @Test
    public void rejectsBrokenReferencesAndAmbiguousOrInvalidRecipes() throws Exception {
        var caves = root.newFolder("caves").toPath();
        var hosts = root.newFolder("biomes").toPath();
        Files.writeString(caves.resolve("noise.json"), "{\"noise\":{\"enabled\":true}}");
        Files.writeString(caves.resolve("broken.json"), """
                {"tunnel":{"width":{"min":7,"max":3},"spacing":{"vertical":0}},
                 "biome":"lost","fluid":"ICE","depth":{"min":16,"max":-20},"fade":false,"pillars":{}}
                """);
        Files.writeString(hosts.resolve("mountains.json"), """
                {"caves":["missing","noise"],"caveProfile":{},"caveMode":"OFF"}
                """);
        String errors = String.join("\n", PackCaveValidator.validate(root.getRoot()));
        for (String key : List.of("mountains.json", "caveMode", "missing", "only one noise", "width", "spacing.vertical",
                "broken.json", "lost", "depth.min", "fade", "pillars", "fluid")) {
            assertTrue(key + " missing in " + errors, errors.contains(key));
        }
    }
}
