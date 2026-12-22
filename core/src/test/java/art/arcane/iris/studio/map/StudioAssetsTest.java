package art.arcane.iris.studio.map;

import art.arcane.iris.testsupport.AtlasRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StudioAssetsTest {
    // Real Mojang downloads, cached between test runs.
    private static final Path CACHE = Path.of("build/mojang-assets");
    private static final Map<String, BlockTextures> BY_VERSION = new LinkedHashMap<>();
    private static BlockTextures textures;

    @BeforeClass
    public static void loadVanillaTextures() throws Exception {
        for (String version : AtlasRegistries.read().keySet()) {
            BY_VERSION.put(version, new BlockTextures(new StudioAssets(Map.of(), () -> StudioAssets.vanilla(version, CACHE))));
        }
        textures = BY_VERSION.values().stream().reduce((first, last) -> last).orElseThrow();
    }

    @Test
    public void coversEveryBlockInEverySupportedRegistry() throws IOException {
        var registries = AtlasRegistries.read();
        try (var input = getClass().getResourceAsStream("/studio-assets/mod-targets.json")) {
            assertNotNull(input);
            var targets = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            assertEquals("Update the Studio registry snapshots for all mod targets",
                    targets.getAsJsonObject().keySet(), registries.keySet());
        }
        Set<String> decoded = new HashSet<>();
        Set<String> invisible = Set.of("air", "cave_air", "void_air", "barrier", "light", "structure_void", "moving_piston");
        assertEquals(invisible, StudioAssets.INVISIBLE);
        for (var registry : registries.entrySet()) {
            assertFalse(registry.getKey(), registry.getValue().isEmpty());
            BlockTextures textures = BY_VERSION.get(registry.getKey());
            decoded.clear();
            for (String name : registry.getValue()) {
                String label = registry.getKey() + " minecraft:" + name;
                NativeBlockState block = block(name);
                if (invisible.contains(name)) {
                    assertTrue(label, textures.model(block).orElseThrow().isEmpty());
                    assertTrue(label, textures.topTexture(block).isEmpty());
                    continue;
                }
                // The marker for unknown mods must never satisfy vanilla coverage.
                var state = textures.readJson("assets/minecraft/blockstates/" + name + ".json");
                assertNotNull(label + " has no Studio blockstate", state);
                if (state.has("variants")) {
                    for (var variant : state.getAsJsonObject("variants").entrySet()) {
                        verifyPlacement(textures, label + "[" + variant.getKey() + "]", variant.getValue(), decoded);
                    }
                } else {
                    for (var part : state.getAsJsonArray("multipart")) {
                        verifyPlacement(textures, label, part.getAsJsonObject().get("apply"), decoded);
                    }
                }
                assertTrue(label + " has no top preview", textures.topTexture(block).isPresent());
                assertTrue(label + " has no model faces", textures.model(block).filter(m -> !m.isEmpty()).isPresent());
            }
        }
    }

    private static void verifyPlacement(BlockTextures textures, String label, JsonElement placement, Set<String> decoded) throws IOException {
        if (placement.isJsonArray()) {
            assertFalse(label, placement.getAsJsonArray().isEmpty());
            for (var option : placement.getAsJsonArray()) {
                verifyPlacement(textures, label, option, decoded);
            }
            return;
        }
        String model = placement.getAsJsonObject().get("model").getAsString();
        var definition = textures.readModel(model);
        assertNotNull(label + " missing " + model, definition.elements());
        assertFalse(label + " empty " + model, definition.elements().isEmpty());
        for (var element : definition.elements()) {
            JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            assertFalse(label + " has no faces in " + model, faces.entrySet().isEmpty());
            for (var face : faces.entrySet()) {
                String ref = face.getValue().getAsJsonObject().get("texture").getAsString();
                String texture = BlockTextures.dereference(ref, definition.textures());
                assertNotNull(label + " unresolved " + ref, texture);
                if (decoded.add(texture)) {
                    var image = textures.readImage(BlockTextures.assetPath(texture, "textures", ".png"));
                    assertNotNull(label + " missing " + texture, image);
                    // Animation strips contain square frames.
                    int width = image.getWidth();
                    assertTrue(label + " invalid frame size " + texture, image.getHeight() % width == 0);
                    // The same decoder as the preview rejects a fully transparent first frame.
                    BlockTextures.BlockTexture.fromImage(image, MinecraftBlockTints.NO_TINT, null);
                }
            }
        }
    }

    @Test
    public void unknownNamespacesUseOnlyTheDebugMarker() throws Exception {
        assertNotNull(getClass().getResource("/assets/iris_test/models/preview.json"));
        assertNull(textures.readJson("assets/iris_test/models/preview.json"));
        assertNull(textures.readImage("assets/example/textures/block/stone.png"));
        assertNull(textures.readJson("data/minecraft/blockstates/stone.json"));
        NativeBlockState custom = mock(NativeBlockState.class);
        when(custom.key()).thenReturn("example:stone");
        var marker = textures.readImage("assets/minecraft/textures/block/debug.png");
        var expected = BlockTextures.BlockTexture.fromImage(marker, MinecraftBlockTints.NO_TINT, null);
        assertArrayEquals(expected.pixels(), textures.topTexture(custom).orElseThrow().pixels());
        assertEquals(6, textures.model(custom).orElseThrow().faces().size());
    }

    @Test
    public void resolvesTintsRotationsAndGeometry() {
        assertEquals(BiomeTint.GRASS, textures.topTexture(block("grass_block")).orElseThrow().biomeTint());
        assertEquals(BiomeTint.WATER, textures.topTexture(block("water")).orElseThrow().biomeTint());
        assertNotEquals(textures.topTexture(block("oak_log[axis=y]")).orElseThrow().averageColor(),
                textures.topTexture(block("oak_log[axis=x]")).orElseThrow().averageColor());
        assertEquals(12, textures.model(block("oak_stairs[half=top,facing=east]")).orElseThrow().faces().size());
        assertEquals(18, textures.model(block("oak_fence[north=true]")).orElseThrow().faces().size());
        assertEquals(4, textures.model(block("poppy")).orElseThrow().faces().size());
    }

    private static final String STONE = "assets/minecraft/textures/block/stone.png";
    private static final String DIRT = "assets/minecraft/textures/block/dirt.png";

    private static byte[] png(int argb) throws IOException {
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    @Test
    public void primaryTopAndModelNeverFetchVanilla() throws IOException {
        var local = new BlockTextures(new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            throw new AssertionError("A complete primary preview must not fetch Minecraft textures");
        }));
        var stone = block("stone");
        assertEquals(0x123456, local.topTexture(stone).orElseThrow().pixels()[0]);
        var faces = local.model(stone).orElseThrow().faces();
        assertEquals(6, faces.size());
        faces.forEach(face -> assertEquals(0x123456, face.texture().pixels()[0]));
    }

    @Test
    public void vanillaFetchesOnceWithoutReplacingPrimaryTextures() throws IOException {
        var calls = new AtomicInteger();
        byte[] dirt = png(0xff654321);
        var assets = new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            calls.incrementAndGet();
            return Map.of(DIRT, dirt, STONE, png(0xff000000));
        });
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
        assertEquals(0xff654321, assets.readImage(DIRT).getRGB(0, 0));
        assertNull(assets.readImage("assets/minecraft/textures/block/water_still.png"));
        assertEquals(1, calls.get());
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
    }

    @Test
    public void unavailableVanillaDoesNotDisablePrimaryTexturesOrRetryEveryFace() throws IOException {
        var calls = new AtomicInteger();
        var assets = new StudioAssets(Map.of(STONE, png(0xff123456)), () -> {
            calls.incrementAndGet();
            throw new IOException("Offline");
        });
        assertNull(assets.readImage(DIRT));
        assertNull(assets.readImage(DIRT));
        assertEquals(1, calls.get());
        assertEquals(0xff123456, assets.readImage(STONE).getRGB(0, 0));
        assertThrows(IOException.class, () -> new StudioAssets(Map.of(), () -> { throw new IOException("Offline"); }));
    }

    @Test
    public void unlistedServerVersionKeepsLatestReleaseTextures() throws IOException {
        var textures = StudioAssets.vanilla("0.0-unlisted", CACHE);
        assertNotNull(textures.get(STONE));
    }

    @Test
    public void unknownServerVersionUsesLatestReleaseTextures() throws IOException {
        assertNotNull(StudioAssets.vanilla(null, CACHE).get(STONE));
    }

    private static NativeBlockState block(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn("minecraft:" + key);
        return state;
    }
}
