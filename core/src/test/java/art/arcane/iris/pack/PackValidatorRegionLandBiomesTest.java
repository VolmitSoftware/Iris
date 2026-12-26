package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackValidatorRegionLandBiomesTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void regionWithoutLandBiomesIsBlockingAndNamesTheRegion() throws IOException {
        List<String> errors = validate("{\"seaBiomes\":[\"ocean\"],\"shoreBiomes\":[\"ocean\"]}");

        assertEquals(List.of("Region 'island' has no landBiomes; every region needs at least one land biome."), errors);
    }

    @Test
    public void regionWithOnlyMissingLandBiomesIsBlocking() throws IOException {
        List<String> errors = validate("{\"landBiomes\":[\"absent\"],\"seaBiomes\":[\"ocean\"]}");

        assertEquals(List.of("Region 'island' has no landBiomes; every region needs at least one land biome."), errors);
    }

    @Test
    public void regionWithLandButNoSeaOrShoreBiomesIsValid() throws IOException {
        List<String> errors = validate("{\"landBiomes\":[\"ocean\"]}");

        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void regionWithLandOfADimensionNeedsNoLandBiomes() throws IOException {
        List<String> errors = validate("{\"land\":{\"dimension\":\"minecraft:overworld\"},\"landBiomes\":[],\"objects\":[]}");

        assertEquals(List.of(), errors);
    }

    @Test
    public void landOfADimensionLeavesNoRoomForTheRegionsOwn() throws IOException {
        List<String> errors = validate("""
                {"land":{"dimension":"minecraft:overworld"},"landBiomes":["ocean"],"seaBiomes":["ocean"],"shoreBiomes":["ocean"],
                "caveBiomes":["ocean"],"caves":["deep"],"caveProfile":{"enabled":true},"hydrologyPolicy":{"moisture":1}}""");

        assertEquals(Stream.of("landBiomes", "seaBiomes", "shoreBiomes", "caveBiomes", "caves", "caveProfile", "hydrologyPolicy")
                .map(field -> "Region 'island' takes its land from minecraft:overworld, so it cannot set " + field + ".").toList(), errors);
    }

    @Test
    public void landNamesADimension() throws IOException {
        assertEquals(List.of("Region 'island' land.dimension must be a dimension key such as minecraft:overworld, but was ''."),
                validate("{\"land\":{}}"));
        assertEquals(List.of("Region 'island' land.dimension must be a dimension key such as minecraft:overworld, but was 'Overworld'."),
                validate("{\"land\":{\"dimension\":\"Overworld\"}}"));
        assertEquals(List.of("Region 'island' land must be an object."), validate("{\"land\":\"minecraft:overworld\"}"));
    }

    @Test
    public void bendAndBorderOfLandHaveLimits() throws IOException {
        assertEquals(List.of(), validate(land("0", "16")));
        assertEquals(List.of(), validate(land("1", "512")));
        assertEquals(2, validate(land("1.1", "15")).size());
        assertEquals(2, validate(land("-0.1", "513")).size());
        assertEquals(2, validate(land("\"half\"", "96.5")).size());
    }

    @Test
    public void dimensionWithLandCannotBeStackedOrTransformed() throws IOException {
        String land = "{\"land\":{\"dimension\":\"minecraft:overworld\"}}";
        String reason = ", because its region 'island' takes its land from another dimension.";

        assertEquals(List.of("Dimension 'main' cannot use terrainTransform" + reason),
                validate(land, "{\"regions\":[\"island\"],\"terrainTransform\":{\"type\":\"any\"}}", null));
        assertEquals(List.of("Dimension 'main' cannot use upperDimension" + reason),
                validate(land, "{\"regions\":[\"island\"],\"upperDimension\":\"other\"}", "{\"regions\":[\"plain\"]}"));
        assertEquals(List.of("Dimension 'other' upperDimension cannot use 'main'" + reason),
                validate(land, "{\"regions\":[\"island\"]}", "{\"regions\":[\"plain\"],\"upperDimension\":\"main\"}"));
        assertEquals(List.of("Dimension 'main' cannot use dimensionStack" + reason),
                validate(land, "{\"regions\":[\"island\"],\"dimensionStack\":{\"dimensions\":[\"other\",\"main\"]}}", "{\"regions\":[\"plain\"]}"));
        assertEquals(List.of("Dimension 'other' dimensionStack cannot use 'main'" + reason),
                validate(land, "{\"regions\":[\"island\"]}", "{\"regions\":[\"plain\"],\"dimensionStack\":{\"dimensions\":[\"main\",\"other\"]}}"));
    }

    private static String land(String bend, String border) {
        return "{\"land\":{\"dimension\":\"minecraft:overworld\",\"bend\":" + bend + ",\"border\":" + border + "}}";
    }

    private List<String> validate(String region) throws IOException {
        return validate(region, "{\"regions\":[\"island\"]}", null);
    }

    /** @param other the file of a second dimension, whose region "plain" has no land of another dimension */
    private List<String> validate(String region, String main, String other) throws IOException {
        File pack = temporaryFolder.newFolder();
        File dimensions = new File(pack, PackValidator.DIMENSIONS_FOLDER);
        File regions = new File(pack, "regions");
        File biomes = new File(pack, "biomes");
        assertTrue(dimensions.mkdirs() && regions.mkdirs() && biomes.mkdirs());
        File dimension = new File(dimensions, "main.json");
        Files.writeString(dimension.toPath(), main);
        File second = new File(dimensions, "other.json");
        if (other != null) {
            Files.writeString(second.toPath(), other);
            Files.writeString(new File(regions, "plain.json").toPath(), "{\"landBiomes\":[\"ocean\"]}");
        }
        Files.writeString(new File(regions, "island.json").toPath(), region);
        Files.writeString(new File(biomes, "ocean.json").toPath(), "{}");
        List<String> errors = new ArrayList<>();
        PackDimensionValidator.validateDimensions(pack, other == null ? new File[]{dimension} : new File[]{dimension, second}, errors, new ArrayList<>());
        return errors;
    }
}
