package art.arcane.iris.studio.map;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StudioResourcesTest {
    @After
    public void reset() {
        StudioResources.bindClient(null);
        StudioResources.bindServer(null, null, null);
    }

    @Test
    public void missingAssetsLeavePreviewsUsable() throws Exception {
        BlockTextures textures = BlockTextures.shared().get();
        assertNull(textures.readJson("assets/missing/blockstates/unknown.json"));
        assertNull(StudioResources.readImage("assets/missing/textures/block/unknown.png"));
        BiomeTintColors colors = textures.biomeColors().vanilla("missing:unknown");
        assertEquals(0x3F76E4, colors.water());
        assertNotEquals(0xFF00FF, colors.grass());
        StudioResources.bindServer(null, null, state -> 0x123456);
        assertEquals(0x123456, BlockPreviewColors.colorOf(mock(NativeBlockState.class)));
    }

    @Test
    public void usesLocalResourcesAndRejectsParentPaths() throws Exception {
        assertEquals("stone", StudioResources.readJson("assets/iris_test/models/preview.json").get("id").getAsString());
        assertNull(StudioResources.readJson("assets/iris_test/../iris_test/models/preview.json"));
        assertNull(StudioResources.readJson("https://example.invalid/model.json"));
    }

    @Test
    public void moddedCubeUsesServerTextureThenWorldPackThenClientOverride() throws Exception {
        NativeBlockState block = mock(NativeBlockState.class);
        when(block.key()).thenReturn("example:marble[polished=true]");
        StudioResources.ServerAssets installed = (assets, namespace, path) -> {
            if (!assets || !namespace.equals("example")) {
                return null;
            }
            return switch (path) {
                case "blockstates/marble.json" -> json("""
                        {"variants":{"polished=true":{"model":"example:block/polished"}}}
                        """);
                case "models/block/polished.json" -> json("""
                        {"parent":"minecraft:block/cube_all","textures":{"all":"example:block/polished"}}
                        """);
                case "textures/block/polished.png" -> new ByteArrayInputStream(png(0xAB1234));
                default -> null;
            };
        };
        StudioResources.bindServer(installed, null, null);
        BlockTextures server = BlockTextures.shared().get();
        assertEquals(0xAB1234, server.topTexture(block).orElseThrow().averageColor());
        assertEquals(6, server.model(block).orElseThrow().faces().size());
        Path file = Files.createTempFile("iris-world-resources", ".zip");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
                zip.putNextEntry(new ZipEntry("assets/example/textures/block/polished.png"));
                zip.write(png(0x336699));
            }
            StudioResources.bindServer(installed, file, null);
            assertEquals(0x336699, BlockTextures.shared().get().topTexture(block).orElseThrow().averageColor());
            StudioResources.bindClient((namespace, path) -> namespace.equals("example") && path.equals("textures/block/polished.png")
                    ? new ByteArrayInputStream(png(0x1234AB)) : null);
            assertEquals(0x1234AB, BlockTextures.shared().get().topTexture(block).orElseThrow().averageColor());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void textureOnlyServerPackRespectsNamespaceAndPillarAxis() throws Exception {
        StudioResources.bindServer((assets, namespace, path) -> {
            if (!assets || !namespace.equals("example")) {
                return null;
            }
            return switch (path) {
                case "textures/block/pillar.png" -> new ByteArrayInputStream(png(0x112233));
                case "textures/block/pillar_top.png" -> new ByteArrayInputStream(png(0x996633));
                default -> null;
            };
        }, null, null);
        BlockTextures textures = BlockTextures.shared().get();
        NativeBlockState block = mock(NativeBlockState.class);
        when(block.key()).thenReturn("example:pillar[axis=y]");
        assertEquals(0x996633, textures.topTexture(block).orElseThrow().averageColor());
        when(block.key()).thenReturn("example:pillar[axis=x]");
        assertEquals(0x112233, textures.topTexture(block).orElseThrow().averageColor());
        BlockModel model = textures.model(block).orElseThrow();
        assertEquals(6, model.faces().size());
        for (BlockModel.Face face : model.faces()) {
            assertEquals(face.cullFace().stepX() == 0 ? 0x112233 : 0x996633, face.texture().averageColor());
        }
        when(block.key()).thenReturn("other:pillar[axis=y]");
        assertTrue(textures.topTexture(block).isEmpty());
        assertTrue(textures.model(block).isEmpty());
    }

    @Test
    public void readsBiomeFromServerDataOnly() throws Exception {
        StudioResources.bindServer((assets, namespace, path) -> {
            if (assets) {
                return null;
            }
            assertEquals("example", namespace);
            assertEquals("worldgen/biome/dune.json", path);
            return json("""
                    {"temperature":0.8,"downfall":0.1,"effects":{"water_color":"#224466"}}
                    """);
        }, null, null);
        assertEquals(0x224466, MinecraftBiomeColors.load().vanilla("example:dune").water());
    }

    private static InputStream json(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] png(int color) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", bytes));
        return bytes.toByteArray();
    }
}
