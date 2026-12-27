package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProceduralObjectValidatorTest {
    @Rule public TemporaryFolder pack = new TemporaryFolder();

    private void write(String path, String content) throws IOException {
        var file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private List<String> validate() {
        var errors = new ArrayList<String>();
        ProceduralObjectValidator.validate(pack.getRoot(), errors);
        return errors;
    }

    @Test
    public void checksMixedPoolsAndZeroBasedPinsWithoutLoadingBlocks() throws IOException {
        write("procedural/oak.json", """
                {"variants":2,"materials":[{"role":"wood","palette":"snippet/palette/oak"}],
                 "parts":[{"stem":{"length":[3,5]}}]}""");
        write("snippet/palette/oak.json", """
                {"palette":[{"block":"minecraft:oak_log"}]}""");
        write("biomes/hill.json", """
                {"proceduralObjects":{"recipes":[{"place":["tree","procedural/oak","procedural/oak#1"]}]}}""");
        assertTrue(validate().toString(), validate().isEmpty());
        for (String key : List.of("oak#2", "oak#-1", "oak#99", "oak#", "oak#01", "unknown")) {
            write("regions/test.json", """
                    {"objects":[{"place":["procedural/%s"]}]}""".formatted(key));
            assertTrue(key, validate().stream().anyMatch(message -> message.contains("invalid object procedural/" + key)));
        }
        write("objects/procedural/oak.iob", "");
        assertTrue(validate().stream().anyMatch(message -> message.contains("already names an .iob")));
    }

    @Test
    public void rejectsMissingRolesAmbiguousShapesAndExcessiveNesting() throws IOException {
        String recipe = """
                {"materials":[{"role":"wood"}],"parts":[%s]}""";
        String part = "{\"stem\":{}}";
        for (int i = 0; i < 25; i++) part = "{\"cluster\":{\"part\":" + part + "}}";
        for (String invalid : List.of(part, "{\"stem\":{},\"blob\":{}}", "{\"role\":\"rock\",\"blob\":{}}")) {
            write("procedural/invalid.json", recipe.formatted(invalid));
            assertTrue(validate().stream().anyMatch(message -> message.contains("procedural/invalid.json")));
        }
    }

    @Test
    public void namesBrokenRecipesInTheOrderOfTheirFiles() throws IOException {
        for (int i = 0; i < 64; i++) {
            write("procedural/%02d.json".formatted(i), i % 2 == 0
                    ? "{\"materials\":[{\"role\":\"wood\"}],\"parts\":[{\"stem\":{}}]}"
                    : "{\"materials\":[{\"role\":\"wood\"}],\"parts\":[{\"role\":\"rock\",\"stem\":{}}]}");
        }
        List<String> listed = PackValidationIo.listJsonRecursive(new File(pack.getRoot(), "procedural")).stream()
                .map(File::getName).filter(name -> Integer.parseInt(name.substring(0, 2)) % 2 == 1).toList();
        List<String> named = validate().stream().map(problem -> problem.substring("procedural/".length(), problem.indexOf(" — "))).toList();
        assertEquals(listed, named);
    }

    private String problemWith(String settings) throws IOException {
        write("procedural/test.json", "{\"materials\":[{\"role\":\"rock\"},{\"role\":\"wood\"}]," + settings + "}");
        List<String> problems = validate();
        return problems.isEmpty() ? "" : problems.getFirst().substring(problems.getFirst().indexOf("— ") + 2);
    }

    @Test
    public void saysWhichParamThemeOrRoleIsUnknownAndWhere() throws IOException {
        String params = "\"params\":[{\"name\":\"tall\",\"value\":[3,9]}],\"themes\":[{\"name\":\"red\",\"materials\":[{\"role\":\"rock\"}]}],";
        assertEquals("", problemWith(params + """
                "parts":[{"when":{"param":"tall","min":4,"theme":"red"},"stem":{"length":{"param":"tall","times":0.5}},"children":[{"choose":[{"part":{}},{"part":{"colony":{}}}]}]}]"""));
        assertEquals("parts[0].stem.length[1]: unknown param tal",
                problemWith(params + "\"parts\":[{\"stem\":{\"length\":[1,{\"param\":\"tal\"}]}}]"));
        assertEquals("parts[0].children[0].when: unknown theme blue",
                problemWith(params + "\"parts\":[{\"stem\":{},\"children\":[{\"when\":{\"theme\":\"blue\"},\"blob\":{}}]}]"));
        assertEquals("parts[0].when: unknown param wide",
                problemWith(params + "\"parts\":[{\"when\":{\"param\":\"wide\"},\"stem\":{}}]"));
        assertEquals("themes[0]: no material has the role bark",
                problemWith("\"themes\":[{\"materials\":[{\"role\":\"bark\"}]}],\"parts\":[{\"stem\":{}}]"));
        assertEquals("params[0]: a uses b, which is not listed before it",
                problemWith("\"params\":[{\"name\":\"a\",\"value\":{\"param\":\"b\"}},{\"name\":\"b\"}],\"parts\":[{\"stem\":{}}]"));
        assertEquals("params[1]: there are two params named a",
                problemWith("\"params\":[{\"name\":\"a\"},{\"name\":\"a\"}],\"parts\":[{\"stem\":{}}]"));
        assertEquals("parts[0].hand.nailRole: unknown role claw", problemWith("\"parts\":[{\"hand\":{\"nailRole\":\"claw\"}}]"));
        assertEquals("parts[0].hand.part: set only one of blob, field", problemWith("\"parts\":[{\"hand\":{\"part\":{\"blob\":{},\"field\":{}}}}]"));
        assertEquals("parts[0].cluster: unknown role moss",
                problemWith("\"parts\":[{\"cluster\":{\"layout\":\"SURFACE\",\"on\":\"moss\",\"part\":{\"stem\":{}}}}]"));
        assertEquals("parts[0].cluster.part: at has no use on a SURFACE layout, which picks its own spots",
                problemWith("\"parts\":[{\"cluster\":{\"layout\":\"SURFACE\",\"part\":{\"at\":0.5,\"stem\":{}}}}]"));
    }

    @Test
    public void saysWhichParamAMaterialNamesThatTheRecipeLacks() throws IOException {
        String recipe = "{\"params\":[{\"name\":\"age\"}],\"materials\":[{\"role\":\"rock\",\"rules\":[{\"block\":\"minecraft:dirt\",\"chance\":{\"param\":\"%s\"}}]}],"
                + "\"themes\":[{\"materials\":[{\"role\":\"rock\",\"rules\":[{\"block\":\"minecraft:dirt\",\"chance\":{\"param\":\"%s\"}}]}]}],\"parts\":[{\"%s\":{}}]}";
        write("procedural/test.json", recipe.formatted("age", "age", "stem"));
        assertEquals(List.of(), validate());
        write("procedural/test.json", recipe.formatted("agee", "age", "stem"));
        assertTrue(validate().toString(), validate().getFirst().endsWith("materials[0].rules[0].chance: unknown param agee"));
        write("procedural/test.json", recipe.formatted("age", "agee", "stem"));
        assertTrue(validate().toString(), validate().getFirst().endsWith("themes[0].materials[0].rules[0].chance: unknown param agee"));
        write("procedural/test.json", recipe.formatted("age", "agee", "building"));
        assertTrue(validate().toString(), validate().getFirst().endsWith("themes[0].materials[0].rules[0].chance: unknown param agee"));
    }

    @Test
    public void saysWhichPartIsLargerThanAnObjectMayBe() throws IOException {
        assertEquals("", problemWith("\"parts\":[{\"stem\":{\"radius\":8}},{\"blob\":{\"radius\":60}},{\"field\":{\"radius\":60,\"height\":90}}]"));
        assertEquals("parts[0].stem reaches further than 256 blocks", problemWith("\"parts\":[{\"stem\":{\"radius\":300}}]"));
        assertEquals("parts[0].children[0].blob reaches further than 256 blocks",
                problemWith("\"parts\":[{\"stem\":{},\"children\":[{\"blob\":{\"radius\":[4,90],\"stretchX\":4}}]}]"));
        assertEquals("parts[0].field reaches further than 256 blocks", problemWith("\"parts\":[{\"field\":{\"radius\":50,\"stretch\":8}}]"));
        assertEquals("parts[0].blob covers more than 32000000 blocks",
                problemWith("\"parts\":[{\"blob\":{\"radius\":95,\"stretchX\":2.6,\"stretchZ\":2.6}}]"));
        assertEquals("a param decides", "", problemWith("\"params\":[{\"name\":\"wide\",\"value\":4}],\"parts\":[{\"stem\":{\"radius\":{\"param\":\"wide\"}}}]"));
        assertEquals("a curve that is only sometimes that wide", "",
                problemWith("\"parts\":[{\"stem\":{},\"children\":[{\"at\":0,\"blob\":{\"radius\":90,\"stretchX\":[[0,1],[1,4]]}}]}]"));
    }

    @Test
    public void saysWhichNumberLiesOutsideItsLimits() throws IOException {
        assertEquals("parts[0].children[0].box.width must be between 1 and 64",
                problemWith("\"parts\":[{\"stem\":{},\"children\":[{\"box\":{\"width\":[4,80]}}]}]"));
        assertEquals("wear.decay must be between 0 and 1", problemWith("\"parts\":[{\"stem\":{}}],\"wear\":{\"decay\":1.5}"));
        write("snippet/procedural-room/hall.json", "{\"furniture\":[{\"count\":99,\"blocks\":[{}]}]}");
        assertEquals("parts[0].building.rooms[0].furniture[0].count must be between 0 and 64",
                problemWith("\"parts\":[{\"building\":{\"rooms\":[\"snippet/procedural-room/hall\"]}}]"));
    }

    @Test
    public void saysWhichGroundDecorationReachesTooFar() throws IOException {
        String decorated = "\"parts\":[{\"stem\":{}}],\"decorations\":[{\"at\":\"%s\",\"block\":\"minecraft:fern\",\"radius\":%s}]";
        assertEquals("", problemWith(decorated.formatted("GROUND", "64")));
        assertEquals("decorations[0]: radius must be at most 64", problemWith(decorated.formatted("GROUND", "[4,65]")));
        assertEquals("only the ground has a radius", "", problemWith(decorated.formatted("SIDE", "65")));
        assertEquals("wear.overgrowth[0]: radius must be at most 64", problemWith("\"parts\":[{\"stem\":{}}],\"wear\":{\"decay\":0.5,"
                + "\"overgrowth\":[{\"at\":\"GROUND\",\"block\":\"minecraft:fern\",\"radius\":70}]}"));
    }

    @Test
    public void aRootRoleNeedsAPartThatPaintsWithIt() throws IOException {
        assertEquals("rootRole wood: no part has that role", problemWith("\"rootRole\":\"wood\",\"parts\":[{\"stem\":{}}]"));
        assertEquals("", problemWith("\"rootRole\":\"wood\",\"parts\":[{\"stem\":{},\"children\":[{\"role\":\"wood\",\"stem\":{}}]}]"));
        assertEquals("the first material is what a part without a role takes", "", problemWith("\"rootRole\":\"rock\",\"parts\":[{\"stem\":{}}]"));
        assertEquals("rootRole rock: no part has that role", problemWith("\"rootRole\":\"rock\",\"parts\":[{\"role\":\"wood\",\"stem\":{}}]"));
    }

    @Test
    public void partsAndMaterialsComeFromSnippets() throws IOException {
        write("snippet/procedural-material/trees/bark.json", "{\"role\":\"bark\",\"block\":\"minecraft:oak_wood\"}");
        write("snippet/procedural-part/trees/twig.json", "{\"role\":\"bark\",\"stem\":{\"length\":2}}");
        write("procedural/test.json", "{\"materials\":[\"snippet/trees/bark\"],\"parts\":[{\"stem\":{},\"children\":[\"snippet/trees/twig\"]}]}");
        assertEquals(List.of(), validate());
        write("snippet/procedural-part/trees/twig.json", "{\"role\":\"leaf\",\"stem\":{\"length\":2}}");
        assertEquals(1, validate().size());
    }

    @Test
    public void aSnippetHoldingSeveralPartsStandsForEachOfThem() throws IOException {
        write("snippet/procedural-part/rocks/pair.json", "[{\"role\":\"stone\",\"stem\":{}},{\"role\":\"stone\",\"stem\":{\"length\":2}}]");
        write("procedural/test.json", "{\"materials\":[{\"role\":\"stone\",\"block\":\"minecraft:stone\"}],\"parts\":[{\"children\":[\"snippet/rocks/pair\"]}]}");
        assertEquals(List.of(), validate());
        write("snippet/procedural-part/rocks/pair.json", "[{\"role\":\"stone\",\"stem\":{}},{\"role\":\"sand\",\"stem\":{}}]");
        assertTrue(validate().getFirst().contains("sand"));
        write("procedural/test.json", "{\"materials\":[{\"role\":\"stone\",\"block\":\"minecraft:stone\"}],\"parts\":[{\"choose\":[{\"part\":\"snippet/rocks/pair\"}]}]}");
        assertTrue(validate().getFirst().contains("several entries"));
    }

    @Test
    public void saysWhichPartHasTooManyShapesOrNone() throws IOException {
        assertEquals("parts[0].colony.part: set only one of blob, field",
                problemWith("\"parts\":[{\"colony\":{\"part\":{\"blob\":{},\"field\":{}}}}]"));
        assertEquals("parts[1] has no shape and no children", problemWith("\"parts\":[{\"stem\":{}},{\"role\":\"rock\"}]"));
        assertEquals("", problemWith("\"parts\":[{\"children\":[{\"stem\":{}}]}]"));
        assertEquals("parts[0].chance must be between 0 and 1", problemWith("\"parts\":[{\"chance\":[0.5,2],\"stem\":{}}]"));
    }

    @Test
    public void knowsTheRolesBuiltPartsPaintWith() throws IOException {
        String decorated = "\"parts\":[{\"%s\":{}}],\"decorations\":[{\"on\":[\"roof\"],\"block\":\"minecraft:moss_carpet\"}]";
        assertEquals("", problemWith(decorated.formatted("building")));
        assertEquals("decorations[0]: unknown role roof", problemWith(decorated.formatted("stem")));
        String themed = "\"parts\":[{\"%s\":{}}],\"themes\":[{\"materials\":[{\"role\":\"roof\"}]}]";
        assertEquals("", problemWith(themed.formatted("building")));
        assertEquals("themes[0]: no material has the role roof", problemWith(themed.formatted("stem")));
    }

    @Test
    public void checksObjectsPlacedAsParts() throws IOException {
        String placing = "\"parts\":[{\"object\":{\"place\":[\"%s\"]}}]";
        write("objects/hut.iob", "");
        write("procedural/oak.json", "{\"materials\":[{\"role\":\"wood\"}],\"parts\":[{\"stem\":{}}]}");
        assertEquals("", problemWith(placing.formatted("hut")));
        assertEquals("", problemWith(placing.formatted("procedural/oak#3")));
        assertEquals("unknown object shed", problemWith(placing.formatted("shed")));
        assertTrue(problemWith(placing.formatted("procedural/elm")).contains("invalid object procedural/elm"));
        write("procedural/oak.json", "{\"materials\":[{\"role\":\"wood\"}],\"parts\":[{\"stem\":{}},{\"object\":{\"place\":[\"procedural/test\"]}}]}");
        assertEquals("Object contains itself: oak > test > oak", problemWith(placing.formatted("procedural/oak")));
    }

    @Test
    public void checksTheObjectsASnippetListPlaces() throws IOException {
        write("procedural/oak.json", "{\"variants\":2,\"materials\":[{\"role\":\"wood\"}],\"parts\":[{\"stem\":{}}]}");
        write("snippet/layout-piece/trees.json", "[{\"place\":[\"procedural/oak#1\"]},{\"place\":[\"procedural/oak#2\"]}]");
        assertEquals(List.of("snippet/layout-piece/trees.json — invalid object procedural/oak#2 (expected #0 through #1)"), validate());
    }

    @Test
    public void readsThemesFromSnippets() throws IOException {
        String recipe = "\"themes\":[\"snippet/procedural-theme/%s\"],\"parts\":[{\"when\":{\"theme\":\"red\"},\"stem\":{}}]";
        write("snippet/procedural-theme/red.json", "{\"name\":\"red\",\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:red_sandstone\"}]}");
        assertEquals("", problemWith(recipe.formatted("red")));
        assertTrue(problemWith(recipe.formatted("blue")).contains("Missing snippet/procedural-theme/blue"));
    }
}
