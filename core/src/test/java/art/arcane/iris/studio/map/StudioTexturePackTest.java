package art.arcane.iris.studio.map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class StudioTexturePackTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private Path pack(String file) throws IOException {
        Path path = temp.getRoot().toPath().resolve(file);
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(1, 2, 0xff123456);
            for (String name : new String[]{"assets/minecraft/textures/block/quartz_pillar_side.png",
                    "assets/minecraft/textures/block/stone.png", "assets/example/textures/block/grass.png",
                    "assets/minecraft/textures/block/../dirt.png", "net/minecraft/Test.class"}) {
                zip.putNextEntry(new ZipEntry(name));
                ImageIO.write(image, "png", zip);
                zip.closeEntry();
            }
        }
        return path;
    }

    @Test
    public void localZipOrJarIsOptInAndOnlySuppliesBlockImages() throws IOException {
        Path data = temp.getRoot().toPath();
        for (String name : new String[]{"client 1.21.1.jar", "pack.zip"}) {
            Path file = pack(name);
            assertTrue(StudioTexturePack.selected(data).isEmpty());
            StudioTexturePack.save(data, file);
            var entries = StudioTexturePack.selected(data);
            assertEquals(3, entries.size());
            var assets = new StudioAssets(entries, () -> { throw new AssertionError("Unexpected fallback"); });
            assertEquals(0xff123456, assets.readImage("assets/minecraft/textures/block/stone.png").getRGB(1, 2));
            assertNotNull(assets.readImage("assets/minecraft/textures/block/quartz_pillar.png"));
            assertThrows(IOException.class, () -> StudioTexturePack.save(data, temp.newFile().toPath()));
            assertEquals(entries.keySet(), StudioTexturePack.selected(data).keySet());
            StudioTexturePack.save(data, null);
            assertTrue(StudioTexturePack.selected(data).isEmpty());
        }
    }

    @Test
    public void missingFileFallsBackWithoutSearchingTheServer() throws IOException {
        var data = temp.getRoot().toPath();
        pack("other.jar");
        Files.writeString(data.resolve("studio-textures.txt"), "missing.jar");
        assertTrue(StudioTexturePack.selected(data).isEmpty());
    }
}
