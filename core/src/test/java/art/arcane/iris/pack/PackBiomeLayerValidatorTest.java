package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackBiomeLayerValidatorTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void acceptsMoreCeilingLayersThanSurfaceLayers() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/nested/cave.json",
                "{\"layers\":[{}],\"caveCeilingLayers\":[{},{},{}]}");

        assertTrue(PackBiomeLayerValidator.validateLayers(new File(pack, "biomes")).isEmpty());
    }

    @Test
    public void respectsIndependentDefaultsWhenFieldsAreAbsent() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/defaulted.json", "{\"name\":\"Defaulted\"}");
        write(pack, "biomes/implicit.json", "{\"caveCeilingLayers\":[{},{}]}");

        assertTrue(PackBiomeLayerValidator.validateLayers(new File(pack, "biomes")).isEmpty());
    }

    @Test
    public void acceptsEqualOrFewerCeilingLayers() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/ok.json", "{\"layers\":[{},{},{}],\"caveCeilingLayers\":[{},{}]}");

        assertTrue(PackBiomeLayerValidator.validateLayers(new File(pack, "biomes")).isEmpty());
    }

    @Test
    public void rejectsNonArrayLayerFields() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/bad.json", "{\"layers\":7,\"caveCeilingLayers\":\"nope\"}");

        assertEquals(List.of(
                "Biome 'bad' layers must be an array.",
                "Biome 'bad' caveCeilingLayers must be an array."
        ), PackBiomeLayerValidator.validateLayers(new File(pack, "biomes")));
    }

    @Test
    public void rejectsNullLayerArraysAndNonObjectElements() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/bad.json", "{\"layers\":null,\"caveCeilingLayers\":[null,7,{},\"snippet/biome-palette/valid\"]}");
        assertEquals(List.of(
                "Biome 'bad' layers must be an array.",
                "Biome 'bad' caveCeilingLayers[0] must be an object or snippet reference.",
                "Biome 'bad' caveCeilingLayers[1] must be an object or snippet reference."
        ), PackBiomeLayerValidator.validateLayers(new File(pack, "biomes")));
    }

    @Test
    public void independentCeilingLayersPassFullPackValidation() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "dimensions/main.json", "{\"regions\":[\"region\"]}");
        write(pack, "regions/region.json", "{\"landBiomes\":[\"biome\"]}");
        write(pack, "biomes/biome.json", "{\"name\":\"Biome\",\"layers\":[{}],\"caveCeilingLayers\":[{},{}]}");

        PackValidationResult result = PackValidator.validate(pack);

        assertTrue(result.getBlockingErrors().toString(), result.isLoadable());
    }

    @Test
    public void rejectsEmbeddedDecoratorWithoutPalette() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/bad.json", "{\"decorators\":[{\"block\":\"minecraft:magma_block\"}]}");

        assertEquals(List.of(
                "Biome 'bad' decorators[0] must declare a non-empty palette."
        ), PackBiomeLayerValidator.validateDecoratorPalettes(
                new File(pack, "biomes"), new File(pack, "snippet/decorator")));
    }

    @Test
    public void rejectsDecoratorSnippetWithoutPalette() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "snippet/decorator/bad.json", "{\"chance\":0.5}");

        assertEquals(List.of(
                "Decorator snippet 'bad' must declare a non-empty palette."
        ), PackBiomeLayerValidator.validateDecoratorPalettes(
                new File(pack, "biomes"), new File(pack, "snippet/decorator")));
    }

    @Test
    public void acceptsDecoratorPalettesAndSnippetReferences() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/ok.json",
                "{\"decorators\":[{\"palette\":[{\"block\":\"minecraft:magma_block\"}]},\"snippet/decorator/ok\"]}");
        write(pack, "snippet/decorator/ok.json",
                "{\"palette\":[{\"block\":\"minecraft:magma_block\"}]}");

        assertTrue(PackBiomeLayerValidator.validateDecoratorPalettes(
                new File(pack, "biomes"), new File(pack, "snippet/decorator")).isEmpty());
    }

    @Test
    public void rejectsDecoratorHeadroomWithItsMinimumAboveItsMaximum() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "biomes/bad.json", "{\"decorators\":["
                + "{\"palette\":[{\"block\":\"minecraft:moss_block\"}],\"headroom\":{\"min\":9,\"max\":4}},"
                + "{\"palette\":[{\"block\":\"minecraft:moss_block\"}],\"headroom\":{\"min\":0,\"max\":300}},"
                + "{\"palette\":[{\"block\":\"minecraft:moss_block\"}],\"headroom\":4},"
                + "{\"palette\":[{\"block\":\"minecraft:moss_block\"}],\"headroom\":{\"min\":4,\"max\":4}}]}");
        write(pack, "snippet/decorator/bad.json",
                "{\"palette\":[{\"block\":\"minecraft:moss_block\"}],\"headroom\":{\"min\":2,\"max\":1}}");

        assertEquals(List.of(
                "Biome 'bad' decorators[0].headroom.min must not exceed headroom.max.",
                "Biome 'bad' decorators[1].headroom.min must be at least 1.",
                "Biome 'bad' decorators[1].headroom.max must be at most 256.",
                "Biome 'bad' decorators[2].headroom must be an object.",
                "Decorator snippet 'bad'.headroom.min must not exceed headroom.max."
        ), PackBiomeLayerValidator.validateDecoratorPalettes(
                new File(pack, "biomes"), new File(pack, "snippet/decorator")));
    }

    @Test
    public void rejectsWallBandsThatAreUpsideDownOrOutOfRange() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        String palette = "{\"partOf\":\"WALL\",\"palette\":[{\"block\":\"minecraft:glow_lichen\"}],\"wallBand\":";
        write(pack, "biomes/bad.json", "{\"decorators\":["
                + palette + "{\"from\":0.8,\"to\":0.2}},"
                + palette + "{\"from\":-1,\"to\":2,\"floorGap\":-1,\"ceilingGap\":300}},"
                + palette + "0.5},"
                + palette + "{\"from\":0.5,\"to\":0.5,\"floorGap\":2}}]}");

        assertEquals(List.of(
                "Biome 'bad' decorators[0].wallBand.from must not exceed wallBand.to.",
                "Biome 'bad' decorators[1].wallBand.from must be at least 0.0.",
                "Biome 'bad' decorators[1].wallBand.to must be at most 1.0.",
                "Biome 'bad' decorators[1].wallBand.floorGap must be at least 0.",
                "Biome 'bad' decorators[1].wallBand.ceilingGap must be at most 256.",
                "Biome 'bad' decorators[2].wallBand must be an object."
        ), PackBiomeLayerValidator.validateDecoratorPalettes(
                new File(pack, "biomes"), new File(pack, "snippet/decorator")));
    }

    private void write(File root, String relative, String content) throws Exception {
        Path target = new File(root, relative).toPath();
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
