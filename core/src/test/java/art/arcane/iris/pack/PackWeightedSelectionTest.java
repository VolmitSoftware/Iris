package art.arcane.iris.pack;

import art.arcane.iris.testsupport.CompatTestPlatform;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackWeightedSelectionTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void weightedCyclesFailButExplicitSelfAndLegacyCyclesAreValid() throws Exception {
        File pack = temp.newFolder();
        CompatTestPlatform.write(pack, "biomes/a.json", """
                {"children":[{"biome":"a","weight":2},"b"]}
                """);
        CompatTestPlatform.write(pack, "biomes/b.json", """
                {"children":["c"]}
                """);
        CompatTestPlatform.write(pack, "biomes/c.json", """
                {"children":["b"]}
                """);
        assertTrue(PackObjectSurfaceValidator.validateObjectSurfaceSupport(pack).isEmpty());
        CompatTestPlatform.write(pack, "biomes/c.json", """
                {"children":["a"]}
                """);
        assertTrue(PackObjectSurfaceValidator.validateObjectSurfaceSupport(pack).stream()
                .anyMatch(error -> error.contains("'a'") && error.contains("cycle")));
    }

    @Test
    public void aRecipeOfAHostIsCheckedLikeAnObject() throws Exception {
        File pack = temp.newFolder();
        CompatTestPlatform.write(pack, "biomes/c.json", """
                {"proceduralObjects":{"recipes":[{"separation":32},{"separation":160}]}}
                """);
        List<String> errors = PackObjectSurfaceValidator.validateObjectSurfaceSupport(pack);
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.getFirst(), errors.getFirst().contains("proceduralObjects.recipes[1]") && errors.getFirst().contains("separation"));
    }

    @Test
    public void badWeightsKeysAndSpacingIdentifyTheirField() throws Exception {
        File pack = temp.newFolder();
        CompatTestPlatform.write(pack, "dimensions/main.json", """
                {"regions":[{"region":"hot","weight":0}]}
                """);
        CompatTestPlatform.write(pack, "regions/hot.json", """
                {"caveBiomes":[{"biome":"c","weight":"3"}],"landBiomes":[{"biome":2}]}
                """);
        CompatTestPlatform.write(pack, "biomes/c.json", """
                {"objects":[{"separation":1024}],"children":[{"biome":"b","weight":1.5}]}
                """);
        List<String> errors = PackObjectSurfaceValidator.validateObjectSurfaceSupport(pack);
        for (String field : List.of("regions[0]", "caveBiomes[0]", "landBiomes[0]", "children[0]", "separation")) {
            assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains(field)));
        }
    }
}
