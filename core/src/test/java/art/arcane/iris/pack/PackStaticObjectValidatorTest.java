package art.arcane.iris.pack;

import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackStaticObjectValidatorTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void acceptsAbsentEmptyAndCompleteStaticObjects() throws Exception {
        File pack = pack();
        assertEquals(List.of(), validate(pack, "{}"));
        assertEquals(List.of(), validate(pack, "{\"staticObjects\":[]}"));
        assertEquals(List.of(), validate(pack, """
                {"staticObjects":[{
                  "object":"landmarks/tower","position":{"x":100,"y":100,"z":-100},
                  "rotation":{"x":-22.5,"y":90,"z":-180},"scale":0.5,
                  "scaleInterpolation":"TRILINEAR","seed":9223372036854775807,"bore":true,"smartBore":true,
                  "edit":[{"find":[{"block":"stone"}],"replace":{"palette":[{"block":"gold_block"}]}}]
                }]}
                """));
    }

    @Test
    public void rejectsMalformedContainersMissingObjectsAndMissingOrigins() throws Exception {
        File pack = pack();
        assertEquals(List.of("Dimension 'main'.staticObjects must be an array."),
                validate(pack, "{\"staticObjects\":null}"));
        assertEquals(List.of("Dimension 'main'.staticObjects[0] must be an object."),
                validate(pack, "{\"staticObjects\":[null]}"));
        List<String> errors = validate(pack, "{\"staticObjects\":[{\"object\":\"missing\"}]}");
        assertEquals(2, errors.size());
        assertContains(errors, ".object references missing object 'missing'");
        assertContains(errors, ".position must be an object");
    }

    @Test
    public void checksAllScalarTypesAndLimits() throws Exception {
        List<String> errors = validate(pack(), """
                {"staticObjects":[{
                  "object":"landmarks/tower","position":{"x":29999985,"y":320,"z":0.5},
                  "rotation":{"x":null,"y":-361,"z":"90"},"scale":0,
                  "scaleInterpolation":"CUBIC","seed":1.5,"bore":null,"smartBore":"true","edit":null
                }]}
                """);
        assertEquals(12, errors.size());
        assertContains(errors, ".position.y must be an integer between -64 and 319");
        assertContains(errors, ".rotation.y must be finite");
        assertContains(errors, ".seed must be an integer");
    }

    @Test
    public void regionsMustExistAndOnlyTheDimensionsOwnEntriesNameThem() throws Exception {
        File pack = pack();
        write(pack, "regions/west.json", "{}");
        String entry = "{\"object\":\"landmarks/tower\",\"position\":{\"y\":100},\"regions\":%s}";
        assertEquals(List.of(), validate(pack, "{\"staticObjects\":[" + entry.formatted("[\"west\"]") + "]}"));
        assertEquals(List.of("Dimension 'main'.staticObjects[0].regions[1] references missing region 'east'."),
                validate(pack, "{\"staticObjects\":[" + entry.formatted("[\"west\",\"east\"]") + "]}"));
        assertEquals(List.of("Dimension 'main'.staticObjects[0].regions must be an array of region load keys."),
                validate(pack, "{\"staticObjects\":[" + entry.formatted("\"west\"") + "]}"));

        List<String> errors = new ArrayList<>();
        PackStaticObjectValidator.validateLandmarkEntries(pack, "objects", new JSONArray("[" + entry.formatted("[\"west\"]") + "]"), -64, 320, errors);
        assertEquals(List.of("objects[0].regions belongs to a dimension's staticObjects, a landmark chooses with its variants."), errors);
    }

    @Test
    public void objectsOfARegionMustFitTheHeightInEveryWorld() throws Exception {
        File pack = pack();
        write(pack, "regions/west.json", "{}");
        new IrisObject(3, 101, 3).write(pack.toPath().resolve("objects/landmarks/tower.iob").toFile());
        String entry = "{\"staticObjects\":[{\"object\":\"landmarks/tower\",\"position\":{\"y\":%d},\"regions\":[\"west\"]%s}]}";
        assertEquals(List.of(), validate(pack, entry.formatted(269, "")));
        assertEquals(List.of(), validate(pack, entry.formatted(-14, "")));
        String error = "Dimension 'main'.staticObjects[0] reaches from Y=%d to Y=%d, outside the dimension height of -64 to 319.";
        assertEquals(List.of(error.formatted(220, 320)), validate(pack, entry.formatted(270, "")));
        assertEquals(List.of(error.formatted(-65, 35)), validate(pack, entry.formatted(-15, "")));
        assertEquals(List.of(), validate(pack, entry.formatted(270, ",\"rotation\":{\"x\":90}")));
        assertEquals(List.of(), validate(pack, entry.formatted(270, ",\"scale\":0.5")));
        String scaled = entry.replaceFirst("\\{", "{\"allObjectScaleFactor\":0.5,");
        assertEquals(List.of(), validate(pack, scaled.formatted(270, "")));
        assertEquals(List.of(error.formatted(220, 320)), validate(pack, scaled.formatted(270, ",\"scale\":1")));
    }

    @Test
    public void optionalFieldsOfARegionalObjectMayBeAbsentWithoutAWarning() throws Exception {
        File pack = pack();
        write(pack, "regions/west.json", "{}");
        String entry = "{\"staticObjects\":[{\"object\":\"landmarks/tower\",\"position\":{\"x\":0,\"y\":100,\"z\":0},\"regions\":[\"west\"]%s}]}";
        PrintStream console = System.err;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        try (PrintStream capture = new PrintStream(printed, true, StandardCharsets.UTF_8)) {
            System.setErr(capture);
            assertEquals(List.of(), validate(pack, entry.formatted("")));
            assertEquals(List.of(), validate(pack, entry.formatted(",\"rotation\":{\"y\":90}")));
        } finally {
            System.setErr(console);
        }
        assertEquals("", printed.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void acceptsAbsentEmptyAndCompleteDragonCrystals() throws Exception {
        File pack = pack();
        write(pack, "regions/west.json", "{}");
        assertEquals(List.of(), validate(pack, "{\"dragonCrystals\":[]}"));
        assertEquals(List.of(), validate(pack, """
                {"dragonCrystals":[
                  {"position":{"x":-144,"y":90,"z":159}},
                  {"position":{"x":5000,"y":90,"z":-5000},"regions":["west"],"fight":false}
                ]}
                """));
    }

    @Test
    public void rejectsMalformedDragonCrystals() throws Exception {
        File pack = pack();
        assertEquals(List.of("Dimension 'main'.dragonCrystals must be an array."), validate(pack, "{\"dragonCrystals\":{}}"));
        List<String> errors = validate(pack, """
                {"dragonCrystals":[null,{"fight":"yes"},
                  {"position":{"x":160,"y":320,"z":0.5},"regions":["east"]},
                  {"position":{"x":30000000,"y":90},"regions":"east","fight":false}
                ]}
                """);
        assertEquals(List.of(
                "Dimension 'main'.dragonCrystals[0] must be an object.",
                "Dimension 'main'.dragonCrystals[1].fight must be a boolean.",
                "Dimension 'main'.dragonCrystals[1].position must be an object or a position-3d snippet reference.",
                "Dimension 'main'.dragonCrystals[2].position.x must be an integer between -144 and 159.",
                "Dimension 'main'.dragonCrystals[2].position.y must be an integer between -64 and 319.",
                "Dimension 'main'.dragonCrystals[2].position.z must be an integer between -144 and 159.",
                "Dimension 'main'.dragonCrystals[2].regions[0] references missing region 'east'.",
                "Dimension 'main'.dragonCrystals[3].position.x must be an integer between -29999984 and 29999984.",
                "Dimension 'main'.dragonCrystals[3].regions must be an array of region load keys."), errors);
    }

    @Test
    public void acceptsAbsentEmptyAndCompleteDragonGateways() throws Exception {
        File pack = pack();
        write(pack, "regions/west.json", "{}");
        assertEquals(List.of(), validate(pack, "{\"dragonGateways\":[]}"));
        PrintStream console = System.err;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        System.setErr(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try {
            assertEquals(List.of(), validate(pack, """
                    {"dragonGateways":[
                      {"position":{"x":-512,"y":-62,"z":511},"returnPosition":{"x":-506,"y":-64,"z":511}},
                      {"position":{"y":317},"returnPosition":{"x":5},"regions":["west"]}
                    ]}
                    """));
        } finally {
            System.setErr(console);
        }
        assertEquals("", printed.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void rejectsMalformedDragonGateways() throws Exception {
        File pack = pack();
        assertEquals(List.of("Dimension 'main'.dragonGateways must be an array."), validate(pack, "{\"dragonGateways\":{}}"));
        List<String> errors = validate(pack, """
                {"dragonGateways":[null,{},
                  {"position":{"x":512,"y":318,"z":-513},"returnPosition":{"x":0.5,"y":320,"z":30000000},"regions":["east"]},
                  {"position":{"x":200,"y":90,"z":5},"returnPosition":{"x":201,"y":87,"z":4}}
                ]}
                """);
        assertEquals(List.of(
                "Dimension 'main'.dragonGateways[0] must be an object.",
                "Dimension 'main'.dragonGateways[1].position must be an object or a position-3d snippet reference.",
                "Dimension 'main'.dragonGateways[1].returnPosition must be an object or a position-3d snippet reference.",
                "Dimension 'main'.dragonGateways[2].position.x must be an integer between -512 and 511.",
                "Dimension 'main'.dragonGateways[2].position.y must be an integer between -62 and 317.",
                "Dimension 'main'.dragonGateways[2].position.z must be an integer between -512 and 511.",
                "Dimension 'main'.dragonGateways[2].returnPosition.x must be an integer between -29999984 and 29999984.",
                "Dimension 'main'.dragonGateways[2].returnPosition.y must be an integer between -64 and 319.",
                "Dimension 'main'.dragonGateways[2].returnPosition.z must be an integer between -29999984 and 29999984.",
                "Dimension 'main'.dragonGateways[2].regions[0] references missing region 'east'.",
                "Dimension 'main'.dragonGateways[3].returnPosition must be outside the box of the gateway, which is 3 blocks wide and reaches from 2 below to 2 above it."), errors);
    }

    @Test
    public void resolvesHeightPositionAndReplacementSnippets() throws Exception {
        File pack = pack();
        write(pack, "snippet/range/tall.json", "{\"min\":-128,\"max\":512}");
        write(pack, "snippet/position-3d/tower.json", "{\"x\":100,\"y\":-128,\"z\":-100}");
        write(pack, "snippet/object-block-replacer/gilded.json",
                "{\"find\":[{\"block\":\"stone\"}],\"replace\":\"snippet/gold\"}");
        write(pack, "snippet/palette/gold.json", "{\"palette\":[{\"block\":\"gold_block\"}]}");

        assertEquals(List.of(), validate(pack, """
                {"dimensionHeight":"snippet/tall","staticObjects":[{
                  "object":"landmarks/tower","position":"snippet/tower","edit":["snippet/gilded"]
                }]}
                """));
    }

    @Test
    public void rejectsInvalidEditsAndUnresolvedSnippets() throws Exception {
        List<String> errors = validate(pack(), """
                {"staticObjects":[{
                  "object":"landmarks/tower","position":"snippet/missing",
                  "edit":[null,{"find":[],"replace":{"palette":[]},"chance":2,"exact":"yes"}]
                }]}
                """);
        assertEquals(6, errors.size());
        assertContains(errors, "references missing position-3d snippet");
        assertContains(errors, ".edit[1].find must be a nonempty array");
        assertContains(errors, ".edit[1].replace.palette must be a nonempty array");
    }

    @Test
    public void dimensionAdmissionRejectsMissingStaticObjectsBeforeRegions() throws Exception {
        File pack = pack();
        write(pack, "dimensions/main.json", """
                {"regions":[],"staticObjects":[{"object":"missing","position":{"y":100}}]}
                """);
        List<String> errors = new ArrayList<>();
        File dimension = new File(pack, "dimensions/main.json");

        PackDimensionValidator.validateDimensions(pack, new File[]{dimension}, errors, new ArrayList<>());

        assertContains(errors, ".object references missing object 'missing'");
        assertContains(errors, "declares no regions");
    }

    private File pack() throws Exception {
        File pack = temporaryFolder.newFolder();
        write(pack, "objects/landmarks/tower.iob", "");
        return pack;
    }

    private static List<String> validate(File pack, String json) {
        List<String> errors = new ArrayList<>();
        PackDimensionValidator.validateStaticObjects(pack, "main", new JSONObject(json), errors);
        return errors;
    }

    private static void assertContains(List<String> errors, String fragment) {
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains(fragment)));
    }

    private static void write(File root, String relative, String content) throws Exception {
        Path path = root.toPath().resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
