package art.arcane.iris.studio.map;

import art.arcane.iris.testsupport.AtlasRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class VolmitAtlasTest {
    private static BlockTextures textures;

    @BeforeClass
    public static void loadBundledAtlas() throws Exception {
        textures = BlockTextures.shared().get();
    }

    @Test
    public void coversEveryBlockInEverySupportedRegistry() throws IOException {
        var registries = AtlasRegistries.read();
        try (var input = getClass().getResourceAsStream("/volmit-atlas/mod-targets.json")) {
            assertNotNull(input);
            var targets = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            assertEquals("Update the atlas registry snapshots for all mod targets",
                    targets.getAsJsonObject().keySet(), registries.keySet());
        }
        Set<String> checked = new HashSet<>();
        Set<String> decoded = new HashSet<>();
        Set<String> invisible = Set.of("air", "cave_air", "void_air", "barrier", "light", "structure_void", "moving_piston");
        assertEquals(invisible, VolmitAtlas.INVISIBLE);
        for (var registry : registries.entrySet()) {
            assertFalse(registry.getKey(), registry.getValue().isEmpty());
            for (String name : registry.getValue()) {
                if (!checked.add(name)) {
                    continue;
                }
                String label = registry.getKey() + " minecraft:" + name;
                NativeBlockState block = block(name);
                if (invisible.contains(name)) {
                    assertTrue(label, textures.model(block).orElseThrow().isEmpty());
                    assertTrue(label, textures.topTexture(block).isEmpty());
                    continue;
                }
                // The marker for unknown mods must never satisfy vanilla coverage.
                var state = VolmitAtlas.readJson("assets/minecraft/blockstates/" + name + ".json");
                assertNotNull(label + " has no atlas blockstate", state);
                if (state.has("variants")) {
                    for (var variant : state.getAsJsonObject("variants").entrySet()) {
                        verifyPlacement(label + "[" + variant.getKey() + "]", variant.getValue(), decoded);
                    }
                } else {
                    for (var part : state.getAsJsonArray("multipart")) {
                        verifyPlacement(label, part.getAsJsonObject().get("apply"), decoded);
                    }
                }
                assertTrue(label + " has no top preview", textures.topTexture(block).isPresent());
                assertTrue(label + " has no model faces", textures.model(block).filter(m -> !m.isEmpty()).isPresent());
            }
        }
    }

    private static void verifyPlacement(String label, JsonElement placement, Set<String> decoded) throws IOException {
        if (placement.isJsonArray()) {
            assertFalse(label, placement.getAsJsonArray().isEmpty());
            for (var option : placement.getAsJsonArray()) {
                verifyPlacement(label, option, decoded);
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
                    var image = VolmitAtlas.readImage(BlockTextures.assetPath(texture, "textures", ".png"));
                    assertNotNull(label + " missing " + texture, image);
                    assertTrue(label + " invalid frame size " + texture, image.getWidth() == 16 && image.getHeight() % 16 == 0);
                    // The same decoder as the preview rejects a fully transparent first frame.
                    BlockTextures.BlockTexture.fromImage(image, MinecraftBlockTints.NO_TINT, null);
                }
            }
        }
    }

    @Test
    public void unknownNamespacesUseOnlyTheAtlasMarker() throws Exception {
        assertNotNull(getClass().getResource("/assets/iris_test/models/preview.json"));
        assertNull(VolmitAtlas.readJson("assets/iris_test/models/preview.json"));
        assertNull(VolmitAtlas.readImage("assets/example/textures/block/stone.png"));
        assertNull(VolmitAtlas.readJson("data/minecraft/blockstates/stone.json"));
        NativeBlockState custom = mock(NativeBlockState.class);
        when(custom.key()).thenReturn("example:stone");
        var marker = VolmitAtlas.readImage("assets/minecraft/textures/block/debug.png");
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

    private static NativeBlockState block(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn("minecraft:" + key);
        return state;
    }
}
