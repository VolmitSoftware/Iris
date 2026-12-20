package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class StudioTextureImportTest {
    private static final String STONE = "assets/minecraft/textures/block/stone.png";
    private static final String CUSTOM = "assets/example/textures/block/tile.png";
    private static final String MODEL = "assets/example/models/block/tile.json";

    @Rule public final TemporaryFolder tmp = new TemporaryFolder();
    private StudioTextureImport resources;
    private IrisPlatform platform;

    @Before
    public void setUp() {
        platform = mock(IrisPlatform.class, CALLS_REAL_METHODS);
        doReturn(tmp.getRoot()).when(platform).dataFolder();
        doReturn("26.4").when(platform).minecraftVersion();
        IrisPlatforms.bind(platform);
        resources = StudioTextureImport.forPlatform(platform);
    }

    @After
    public void reset() {
        StudioResources.bindClient(null);
        StudioResources.bindServer(null, null, null);
        IrisPlatforms.unbind();
    }

    @Test
    public void keepsOnlyPreviewAssetsAndSurvivesRemovalOfOriginal() throws Exception {
        Path source = tmp.newFile("custom.ZIP").toPath();
        zip(source, Map.of(CUSTOM, png(0x112233), MODEL, "{}".getBytes(),
                "assets/example/sounds/test.ogg", new byte[] {1},
                "assets/example/textures/block/../../escape.png", new byte[] {1}));
        assertEquals(1, resources.install(source));
        Files.delete(source);
        try (ZipFile pack = new ZipFile(resources.pack().toFile())) {
            assertEquals(2, pack.size());
            assertNotNull(pack.getEntry(MODEL));
        }
        assertEquals(0x112233, rgb(CUSTOM));
        doReturn("26.3").when(platform).minecraftVersion();
        assertNull(StudioResources.readImage(CUSTOM));
    }

    @Test
    public void keepsVanillaAsBaseAndRespectsLocalOverrides() throws Exception {
        Files.createDirectories(resources.directory());
        zip(resources.vanilla(), Map.of(STONE, png(1)));
        assertEquals(1, rgb(STONE));
        StudioResources.bindServer((assets, ns, path) -> new ByteArrayInputStream(png(2)), null, null);
        assertEquals(2, rgb(STONE));
        Path source = tmp.newFile("pack.zip").toPath();
        zip(source, Map.of(STONE, png(3)));
        resources.install(source);
        assertEquals(3, rgb(STONE));
        zip(platform.dataFolderNoCreate("studio-resources.zip").toPath(), Map.of(STONE, png(4)));
        assertEquals(4, rgb(STONE));
        Path world = tmp.newFile("world.zip").toPath();
        zip(world, Map.of(STONE, png(5)));
        StudioResources.bindServer(null, world, null);
        assertEquals(5, rgb(STONE));
        StudioResources.bindClient((ns, path) -> new ByteArrayInputStream(png(6)));
        assertEquals(6, rgb(STONE));
    }

    @Test
    public void rejectsBrokenOrUnrelatedPacksWithoutReplacingGoodCache() throws Exception {
        Path source = tmp.newFile("pack.zip").toPath();
        zip(source, Map.of(STONE, png(7)));
        resources.install(source);
        zip(source, Map.of(STONE, new byte[] {1, 2}));
        assertThrows(IOException.class, () -> resources.install(source));
        zip(source, Map.of(STONE, png(8), MODEL, "[".getBytes()));
        assertThrows(IOException.class, () -> resources.install(source));
        zip(source, Map.of("wrapper/" + STONE, png(8)));
        assertThrows(IOException.class, () -> resources.install(source));
        zip(source, Map.of("mod.class", new byte[] {1}, STONE, png(8)));
        assertThrows(IOException.class, () -> resources.install(source));
        assertEquals(7, rgb(STONE));
        zip(source, Map.of(STONE, png(9)));
        resources.install(source);
        assertEquals(9, rgb(STONE));
    }

    @Test
    public void clientMustMatchEvenIfVersionAndFilenameLookRight() throws Exception {
        Path source = tmp.newFile("26.4.jar").toPath();
        zip(source, Map.of("version.json", "{\"id\":\"26.4\"}".getBytes(), STONE, png(123)));
        assertTrue(resources.supportsClient());
        assertThrows(IOException.class, () -> resources.install(source));
        assertFalse(Files.exists(resources.vanilla()));
        doReturn("27.1").when(platform).minecraftVersion();
        assertFalse(StudioTextureImport.forPlatform(platform).supportsClient());
        doReturn("../outside").when(platform).minecraftVersion();
        assertNull(StudioTextureImport.forPlatform(platform));
    }

    private static int rgb(String path) throws IOException {
        return StudioResources.readImage(path).getRGB(0, 0) & 0xffffff;
    }

    private static byte[] png(int rgb) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static void zip(Path path, Map<String, byte[]> contents) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(path))) {
            for (var entry : contents.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
    }
}
