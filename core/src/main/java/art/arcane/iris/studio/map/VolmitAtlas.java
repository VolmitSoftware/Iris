package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.studio.VolmitAtlasSource;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Studio indexes a single verified atlas in memory on its background texture loader. */
final class VolmitAtlas {
    static final Set<String> INVISIBLE = Set.of("air", "cave_air", "void_air", "barrier", "light",
            "structure_void", "moving_piston");
    private static volatile Map<String, byte[]> entries;

    private VolmitAtlas() {
    }

    static synchronized void requireLoaded() {
        if (entries != null) {
            return;
        }
        try {
            entries = index(VolmitAtlasSource.load(IrisPlatforms.getOrNull() != null));
        } catch (IOException error) {
            throw new UncheckedIOException("Could not load VolmitAtlas", error);
        }
    }

    private static Map<String, byte[]> index(byte[] archive) throws IOException {
        Map<String, byte[]> result = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (name.startsWith("assets/minecraft/textures/block/") && name.endsWith(".png")) {
                    result.put(name, zip.readAllBytes());
                } else if (name.endsWith(".json") && (name.startsWith("studio/blockstates/")
                        || name.startsWith("studio/models/block/volmitatlas/"))) {
                    result.put("assets/minecraft/" + name.substring("studio/".length()), zip.readAllBytes());
                }
            }
        }
        if (!result.containsKey("assets/minecraft/textures/block/debug.png")) {
            throw new IOException("Incomplete VolmitAtlas");
        }
        return result;
    }

    static JsonObject readJson(String path) {
        byte[] bytes = entries.get(path);
        return bytes == null ? null : JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    static BufferedImage readImage(String path) throws IOException {
        byte[] bytes = entries.get(path);
        return bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
    }
}
