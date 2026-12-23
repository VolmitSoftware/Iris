package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackCaveValidatorTest {
    @Rule public TemporaryFolder root = new TemporaryFolder();

    @Test
    public void checksEveryPillarForm() throws Exception {
        var caves = root.newFolder("caves").toPath();
        root.newFolder("biomes");
        Files.writeString(caves.resolve("good.json"), """
                {"cavern":{"pillars":{"forms":[{"shape":"HEXAGONS","weight":3,"thickness":{"min":4,"max":14},"foot":2},{"shape":"ARCH"}]}}}
                """);
        assertEquals(List.of(), PackCaveValidator.validate(root.getRoot()));
        Files.writeString(caves.resolve("bad.json"), """
                {"cavern":{"pillars":{"biome":"lost","forms":[{"shape":"BALLOON"},{"shape":"CONE","foot":40,"tilt":1}]}}}
                """);
        String errors = String.join("\n", PackCaveValidator.validate(root.getRoot()));
        for (String part : List.of("unknown biome lost", "forms[0].shape", "forms[1].foot is 40", "forms[1].tilt")) {
            assertTrue(part + " missing in " + errors, errors.contains(part));
        }
    }

    @Test
    public void aNoiseCaveNamesItsBiomeAndNothingElse() throws Exception {
        var caves = root.newFolder("caves").toPath();
        Files.writeString(root.newFolder("biomes").toPath().resolve("ice.json"), "{}");
        Files.writeString(caves.resolve("upper.json"), "{\"biome\":\"ice\",\"noise\":{\"enabled\":true}}");
        assertEquals(List.of(), PackCaveValidator.validate(root.getRoot()));
        Files.writeString(caves.resolve("upper.json"), "{\"biome\":\"lost\",\"priority\":2,\"noise\":{\"enabled\":true}}");
        String errors = String.join("\n", PackCaveValidator.validate(root.getRoot()));
        assertTrue(errors, errors.contains("unknown biome lost") && errors.contains("move priority") && !errors.contains("move biome"));
    }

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
