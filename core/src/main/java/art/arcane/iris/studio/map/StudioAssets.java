package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.mojang.MojangAssets;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Iris preview shapes with block textures from the operator's pack, then vanilla Minecraft: packed into mod jars,
 * fetched from Mojang by the plugin.
 */
final class StudioAssets {
    static final Set<String> INVISIBLE = Set.of("air", "cave_air", "void_air", "barrier", "light",
            "structure_void", "moving_piston");
    static final String BLOCKS = "assets/minecraft/textures/block/";
    private static final String BUNDLED = "/iris/studio/minecraft-blocks.zip";

    @FunctionalInterface
    interface Textures {
        Map<String, byte[]> fetch() throws IOException;
    }

    private final JsonObject models;
    private final Map<String, byte[]> primary;
    private final CompletableFuture<Map<String, byte[]>> vanillaTextures;

    StudioAssets(Map<String, byte[]> primary, Textures vanilla) throws IOException {
        this.primary = primary;
        try (var input = StudioAssets.class.getResourceAsStream("/iris/studio/preview-models.json")) {
            if (input == null) {
                throw new IOException("Missing Studio preview models");
            }
            models = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        // If neither source is available, fail the shared load so a later preview can retry.
        if (primary.isEmpty()) {
            vanillaTextures = CompletableFuture.completedFuture(vanilla.fetch());
            return;
        }
        // Download off the render threads; faces from the selected pack draw meanwhile.
        vanillaTextures = CompletableFuture.supplyAsync(() -> {
            try {
                return vanilla.fetch();
            } catch (IOException | RuntimeException unavailable) {
                // Do not retry a failed network request for every missing block face.
                IrisLogging.warn("Minecraft textures unavailable (%s). Showing available textures.", unavailable.getMessage());
                return Map.of();
            }
        });
    }

    static StudioAssets load() {
        try {
            var platform = IrisPlatforms.getOrNull();
            if (platform == null) {
                throw new IOException("Studio previews need a running Iris platform");
            }
            var data = platform.dataFolder().toPath();
            String version = platform.minecraftVersion();
            Textures vanilla = StudioAssets.class.getResource(BUNDLED) != null
                    ? StudioAssets::bundled
                    : () -> vanilla(version, data.resolve("cache/minecraft"));
            return new StudioAssets(StudioTexturePack.selected(data), vanilla);
        } catch (IOException error) {
            throw new UncheckedIOException("Could not load Studio preview assets", error);
        }
    }

    /**
     * Fetches only block textures from Mojang, cached under {@code cache}. The server's version wins; the latest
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
        if (version != null) {
            try {
                blocks(version, cache, textures);
            } catch (IOException | RuntimeException unavailable) {
                // Pre-releases and unlisted builds keep the latest release's textures.
                IrisLogging.warn("Minecraft %s textures unavailable (%s).", version, unavailable.getMessage());
                failure = unavailable instanceof IOException io ? io : new IOException(unavailable);
            }
        }
        if (textures.isEmpty()) {
            throw failure == null ? new IOException("No Minecraft block textures") : failure;
        }
        StudioTexturePack.aliases(textures);
        return textures;
    }

    /** Mod jars carry their version's vanilla block textures, packed at build time. */
    static Map<String, byte[]> bundled() throws IOException {
        Map<String, byte[]> textures = new HashMap<>();
        try (var input = StudioAssets.class.getResourceAsStream(BUNDLED)) {
            if (input == null) {
                throw new IOException("Missing " + BUNDLED);
            }
            try (var zip = new ZipInputStream(input)) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    if (isTexture(entry.getName())) {
                        textures.put(entry.getName(), zip.readAllBytes());
                    }
                }
            }
        }
        StudioTexturePack.aliases(textures);
        return textures;
    }

    private static void blocks(String version, Path cache, Map<String, byte[]> into) throws IOException {
        MojangAssets assets = MojangAssets.open(version, cache);
        for (Map.Entry<String, byte[]> file : assets.fetch(assets.names(BLOCKS)).entrySet()) {
            if (file.getKey().endsWith(".png")) {
                into.put(file.getKey(), file.getValue());
            }
        }
    }

    private byte[] vanillaTexture(String path) {
        return vanillaTextures.join().get(path);
    }

    private static boolean isTexture(String path) {
        return path.startsWith(BLOCKS) && path.endsWith(".png");
    }

    JsonObject readJson(String path) {
        return models.getAsJsonObject(path);
    }

    BufferedImage readImage(String path) throws IOException {
        if (!isTexture(path)) {
            return null;
        }
        byte[] bytes = primary.get(path);
        if (bytes == null) {
            bytes = vanillaTexture(path);
        }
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
