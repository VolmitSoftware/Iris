package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.mojang.MojangAssets;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The shapes of every block with the textures they are drawn with.
 */
final class StudioAssets {
    static final Set<String> INVISIBLE = Set.of("air", "cave_air", "void_air", "barrier", "light",
            "structure_void", "moving_piston");
    static final String BLOCKS = "assets/minecraft/textures/block/";
    private static final String MODELS = "/iris/studio/preview-models.json";

    private final JsonObject models;
    private final Map<String, byte[]> textures;

    /** @param textures the PNG of every block texture, by its path in a resource pack */
    StudioAssets(Map<String, byte[]> textures) throws IOException {
        this.textures = textures;
        try (InputStream input = StudioAssets.class.getResourceAsStream(MODELS)) {
            if (input == null) {
                throw new IOException("Missing " + MODELS);
            }
            models = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    /**
     * Fetches only block textures from Mojang, cached under {@code cache}. The given version wins; the latest
     * release fills blocks that older versions draw as entities, such as signs and beds.
     */
    static Map<String, byte[]> vanilla(String version, Path cache) throws IOException {
        Map<String, byte[]> textures = new HashMap<>();
        IOException failure = null;
        String latest = null;
        try {
            latest = MojangAssets.latestRelease(cache);
            if (!latest.equals(version)) {
                blocks(latest, cache, textures);
            }
        } catch (IOException | RuntimeException unavailable) {
            failure = unavailable instanceof IOException io ? io : new IOException(unavailable);
        }
        try {
            blocks(version, cache, textures);
        } catch (IOException | RuntimeException unavailable) {
            // Pre-releases and unlisted builds keep the latest release's textures.
            IrisLogging.warn("Minecraft %s textures unavailable (%s).", version, unavailable.getMessage());
            failure = unavailable instanceof IOException io ? io : new IOException(unavailable);
        }
        if (textures.isEmpty()) {
            throw failure == null ? new IOException("No Minecraft block textures") : failure;
        }
        aliases(textures);
        return textures;
    }

    /** Names that changed between Minecraft versions resolve to whichever image exists. */
    private static void aliases(Map<String, byte[]> textures) {
        for (String pillar : new String[]{"purpur_pillar", "quartz_pillar"}) {
            alias(textures, pillar, pillar + "_side");
        }
        alias(textures, "short_grass", "grass");
        alias(textures, "iron_chain", "chain");
        alias(textures, "chain", "iron_chain");
    }

    private static void alias(Map<String, byte[]> textures, String name, String alternative) {
        byte[] png = textures.get(BLOCKS + alternative + ".png");
        if (png != null) {
            textures.putIfAbsent(BLOCKS + name + ".png", png);
        }
    }

    private static void blocks(String version, Path cache, Map<String, byte[]> into) throws IOException {
        MojangAssets assets = MojangAssets.open(version, cache);
        for (Map.Entry<String, byte[]> file : assets.fetch(assets.names(BLOCKS)).entrySet()) {
            if (file.getKey().endsWith(".png")) {
                into.put(file.getKey(), file.getValue());
            }
        }
    }

    JsonObject readJson(String path) {
        return models.getAsJsonObject(path);
    }

    BufferedImage readImage(String path) throws IOException {
        byte[] bytes = textures.get(path);
        return bytes == null ? null : withPlainGrey(ImageIO.read(new ByteArrayInputStream(bytes)));
    }

    /** Java takes the values of a grey picture for linear light and brightens them; the game takes them as they are. */
    private static BufferedImage withPlainGrey(BufferedImage image) {
        if (image == null || image.getColorModel().getColorSpace().getType() != ColorSpace.TYPE_GRAY) {
            return image;
        }
        Raster samples = image.getRaster();
        int shift = image.getColorModel().getComponentSize(0) - 8;
        BufferedImage plain = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int grey = samples.getSample(x, y, 0) >> shift;
                int alpha = samples.getNumBands() > 1 ? samples.getSample(x, y, 1) >> shift : 0xFF;
                plain.setRGB(x, y, alpha << 24 | grey << 16 | grey << 8 | grey);
            }
        }
        return plain;
    }
}
