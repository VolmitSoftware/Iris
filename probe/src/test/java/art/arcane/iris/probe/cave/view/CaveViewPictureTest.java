package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import art.arcane.iris.probe.cave.CaveVolume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.IntPredicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A long room with a floor, a ceiling and side walls of different colours. */
public final class CaveViewPictureTest {
    private static final int HEIGHT = 32;
    private static final int WEST = 20;
    private static final int EAST = 28;
    private static final int FLOOR = 10;
    private static final int CEILING = 18;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final CaveBlocks blocks = new CaveBlocks();
    private CaveScene scene;

    @Before
    public void room() throws IOException {
        File file = folder.newFile();
        try (FakeClientJar jar = new FakeClientJar(file)) {
            jar.plainBlock("grey", 0xFF808080).plainBlock("green", 0xFF20C020).plainBlock("blue", 0xFF2020C0).plainBlock("red", 0xFFC02020)
                    .plainBlock("yellow", 0xFFC0C020).texture("water_still", 0xFF909090).texture("lava_still", 0xFFFF8000);
        }
        CaveVolume volume = new CaveVolume(0, 0, 1, HEIGHT, 0);
        for (int chunk = 0; chunk < 9; chunk++) {
            int chunkX = chunk % 3 - 1;
            int chunkZ = chunk / 3 - 1;
            int[] cells = new int[HEIGHT << 8];
            for (int index = 0; index < cells.length; index++) {
                cells[index] = blocks.of(block((chunkX + 1) * 16 + (index & 15), index >> 8, (chunkZ + 1) * 16 + (index >> 4 & 15))).id();
            }
            volume.put(new CaveVolume.Chunk(chunkX, chunkZ, cells, new short[HEIGHT << 8], new short[HEIGHT << 8], new int[256]));
        }
        try (BlockAssets assets = new BlockAssets(file.toPath())) {
            scene = new CaveScene(volume, blocks, assets);
        }
    }

    private static String block(int x, int y, int z) {
        boolean inside = z >= 8 && z < 40;
        if (inside && x >= WEST && x < EAST && y > FLOOR && y < CEILING) {
            return "minecraft:air";
        }
        if (inside && y > FLOOR && y < CEILING) {
            return x < WEST ? "minecraft:red" : "minecraft:blue";
        }
        return y <= FLOOR ? "minecraft:green" : y >= CEILING ? "minecraft:yellow" : "minecraft:grey";
    }

    @Test
    public void aPictureLookingNorthHasEastOnTheRightAndTheFloorBelow() {
        CavePainter painter = new CavePainter(scene, air(), "room");
        BufferedImage image = painter.view(new CaveVantage.View(24D, FLOOR + 1D + CaveVantage.EYE, 36D, 180D, 0D, 28D, 0D), 1);

        assertEquals("floor", "green", hue(image, CavePainter.WIDTH / 2, CavePainter.HEIGHT - 60));
        assertEquals("ceiling", "yellow", hue(image, CavePainter.WIDTH / 2, 20));
        assertEquals("west wall", "red", hue(image, 20, CavePainter.HEIGHT / 2));
        assertEquals("east wall", "blue", hue(image, CavePainter.WIDTH - 20, CavePainter.HEIGHT / 2));
    }

    @Test
    public void viewsStandOnTheFloorAndLookDownTheRoom() {
        List<CaveVantage.View> views = new CaveVantage(scene, air()).choose(2);

        assertEquals(2, views.size());
        for (CaveVantage.View view : views) {
            assertEquals(FLOOR + 1D + CaveVantage.EYE, view.y(), 1.0E-9D);
        }
        double[] forward = views.getFirst().forward();
        assertTrue("the room is long from north to south", Math.abs(forward[2]) > 0.8D);
        assertTrue("it looks away from the near wall", forward[2] > 0D == views.getFirst().z() < 24D);
    }

    private IntPredicate air() {
        return (int index) -> scene.cells[index] == 0;
    }

    private static String hue(BufferedImage image, int x, int y) {
        int pixel = image.getRGB(x, y);
        int red = (pixel >> 16) & 255;
        int green = (pixel >> 8) & 255;
        int blue = pixel & 255;
        int half = Math.max(red, Math.max(green, blue)) * 3 / 4;
        return red > half ? green > half ? "yellow" : "red" : green > half ? "green" : blue > half ? "blue" : "grey";
    }
}
