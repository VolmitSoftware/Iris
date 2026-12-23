package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class CaveViewAssetsTest {
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int WHITE = 0xFFFFFFFF;
    private static final String SIGN = """
            {"parent": "minecraft:block/rock", "elements": [{"from": [4, 0, 0], "to": [12, 16, 2],
              "faces": {"north": {"texture": "#all", "cullface": "north"}}}]}""";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aCubeShowsItsTextureUprightOnEverySide() throws IOException {
        try (BlockAssets assets = assets("rock", "{\"variants\": {\"\": {\"model\": \"block/rock\"}}}")) {
            BlockShape shape = shape(assets, "minecraft:rock");

            assertTrue(shape.opaque);
            for (int face = 2; face < 6; face++) {
                BlockQuad quad = shape.faces[face][0];
                assertEquals("top left of face " + face, RED, quad.pixel(0.1D, 0.1D));
                assertEquals("bottom left of face " + face, BLUE, quad.pixel(0.1D, 0.9D));
                assertEquals("the texture's left edge runs down face " + face, -1D, quad.down()[1], 1.0E-9D);
            }
        }
    }

    @Test
    public void aTurnedVariantFacesTheWayItsStateSays() throws IOException {
        String states = "{\"variants\": {\"facing=north\": {\"model\": \"block/sign\"}, \"facing=east\": {\"model\": \"block/sign\", \"y\": 90},"
                + "\"facing=up\": {\"model\": \"block/sign\", \"x\": 270}}}";
        try (BlockAssets assets = assets("sign", states)) {
            assertArrayEquals(new double[]{0D, 0D, -1D}, normal(assets, "minecraft:sign[facing=north]"), 1.0E-9D);
            assertArrayEquals(new double[]{1D, 0D, 0D}, normal(assets, "minecraft:sign[facing=east]"), 1.0E-9D);
            assertArrayEquals(new double[]{0D, 1D, 0D}, normal(assets, "minecraft:sign[facing=up]"), 1.0E-9D);
            assertArrayEquals("a state without a facing", new double[]{0D, 0D, -1D}, normal(assets, "minecraft:sign"), 1.0E-9D);
        }
    }

    @Test
    public void multipartsAddEveryPartThatHolds() throws IOException {
        String states = "{\"multipart\": [{\"when\": {\"north\": \"true\"}, \"apply\": {\"model\": \"block/sign\"}},"
                + "{\"when\": {\"OR\": [{\"east\": \"true\"}, {\"west\": \"low|tall\"}]}, \"apply\": {\"model\": \"block/sign\", \"y\": 90}}]}";
        try (BlockAssets assets = assets("moss", states)) {
            assertEquals(1, shape(assets, "minecraft:moss[north=true]").quads.length);
            assertEquals(2, shape(assets, "minecraft:moss[north=true,west=tall]").quads.length);
            assertFalse(shape(assets, "minecraft:moss[north=true]").cube);
        }
    }

    @Test
    public void aBlockWithoutAModelIsDrawnAsABoxAndReported() throws IOException {
        try (BlockAssets assets = assets("rock", "{\"variants\": {}}")) {
            assertEquals(6, shape(assets, "minecraft:chest").quads.length);
            assertEquals(List.of("chest"), List.copyOf(assets.unmodelled()));
        }
    }

    private static double[] normal(BlockAssets assets, String state) {
        return shape(assets, state).quads[0].normal();
    }

    private static BlockShape shape(BlockAssets assets, String state) {
        return assets.shapes(new CaveBlocks().of(state)).getFirst().shape();
    }

    private BlockAssets assets(String name, String states) throws IOException {
        int[] corners = new int[256];
        for (int pixel = 0; pixel < 256; pixel++) {
            boolean left = pixel % 16 < 8;
            corners[pixel] = pixel < 128 ? left ? RED : GREEN : left ? BLUE : WHITE;
        }
        File file = folder.newFile();
        try (FakeClientJar jar = new FakeClientJar(file)) {
            jar.json("blockstates/" + name, states).json("models/block/sign", SIGN).texture("corners", corners).texture("chest", RED)
                    .json("models/block/rock", "{\"parent\": \"block/cube\", \"textures\": {\"all\": \"block/corners\"}}");
        }
        return new BlockAssets(file.toPath());
    }
}
