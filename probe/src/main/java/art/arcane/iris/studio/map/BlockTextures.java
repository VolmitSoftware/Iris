/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

final class BlockTextures {
    private static final String DEFAULT_NAMESPACE = "minecraft";
    private static final int MAX_MODEL_PARENTS = 16;
    private static final int MAX_TEXTURE_REFERENCES = 16;
    static final int NO_TINT_INDEX = -1;
    private final MinecraftBiomeColors biomeColors = new MinecraftBiomeColors();
    private final StudioAssets assets;
    private final Map<String, Optional<BlockModel>> resolvedModels = new ConcurrentHashMap<>();
    private final Map<String, Optional<BlockTexture>> faceTextures = new ConcurrentHashMap<>();
    private final BlockModelBuilder modelBuilder = new BlockModelBuilder(this);

    BlockTextures(StudioAssets assets) {
        this.assets = assets;
    }

    MinecraftBiomeColors biomeColors() {
        return biomeColors;
    }

    /**
     * What the block looks like from every side, for drawing it in 3D.
     */
    Optional<BlockModel> model(NativeBlockState block) {
        return resolvedModels.computeIfAbsent(block.key(), modelBuilder::build);
    }

    // Unregistered mod blocks use the atlas marker, never a same-named vanilla block.
    Optional<BlockTexture> placeholder(BlockStateId state) {
        return state.invisible() ? Optional.empty() : faceTexture(state, "minecraft:block/debug", NO_TINT_INDEX);
    }

    /**
     * One model face's texture with the block's tint, shared by every block state that uses it.
     */
    Optional<BlockTexture> faceTexture(BlockStateId state, String texture, int tintIndex) {
        int fixedTint = MinecraftBlockTints.fixedTint(state.name(), state.properties(), tintIndex);
        BiomeTint biomeTint = MinecraftBlockTints.biomeTint(state.name(), tintIndex).orElse(null);
        return faceTextures.computeIfAbsent(texture + "|" + fixedTint + "|" + biomeTint, key -> {
            try {
                BufferedImage image = readImage(assetPath(texture, "textures", ".png"));
                return image == null ? Optional.empty() : Optional.of(BlockTexture.fromImage(image, fixedTint, biomeTint));
            } catch (IOException | RuntimeException error) {
                return Optional.empty();
            }
        });
    }

    ModelDefinition readModel(String modelReference) throws IOException {
        Map<String, String> textures = new HashMap<>();
        JsonArray elements = null;
        String current = modelReference;
        for (int depth = 0; current != null && depth < MAX_MODEL_PARENTS; depth++) {
            JsonObject model = readJson(assetPath(current, "models", ".json"));
            if (model == null) {
                break;
            }
            if (model.has("textures")) {
                for (Map.Entry<String, JsonElement> texture : model.getAsJsonObject("textures").entrySet()) {
                    textures.putIfAbsent(texture.getKey(), spriteName(texture.getValue()));
                }
            }
            if (elements == null && model.has("elements")) {
                elements = model.getAsJsonArray("elements");
            }
            current = model.has("parent") ? model.get("parent").getAsString() : null;
        }
        return new ModelDefinition(textures, elements);
    }

    // Since 1.21.? a texture can also be an object naming its sprite, like glass's {"sprite": ..., "force_translucent": true}.
    private static String spriteName(JsonElement texture) {
        return texture.isJsonObject() ? texture.getAsJsonObject().get("sprite").getAsString() : texture.getAsString();
    }

    static int tintIndexOf(JsonObject face) {
        return face.has("tintindex") ? face.get("tintindex").getAsInt() : NO_TINT_INDEX;
    }

    static String dereference(String reference, Map<String, String> textures) {
        String resolved = reference;
        for (int hop = 0; resolved != null && resolved.startsWith("#") && hop < MAX_TEXTURE_REFERENCES; hop++) {
            resolved = textures.get(resolved.substring(1));
        }
        return resolved == null || resolved.startsWith("#") ? null : resolved;
    }

    static boolean variantMatches(String variantKey, Map<String, String> properties) {
        if (variantKey.isEmpty()) {
            return true;
        }
        for (String condition : variantKey.split(",")) {
            String[] pair = condition.split("=", 2);
            if (pair.length != 2 || !pair[1].equals(properties.get(pair[0]))) {
                return false;
            }
        }
        return true;
    }

    static boolean conditionMatches(JsonObject condition, Map<String, String> properties) {
        if (condition.has("OR")) {
            for (JsonElement option : condition.getAsJsonArray("OR")) {
                if (conditionMatches(option.getAsJsonObject(), properties)) {
                    return true;
                }
            }
            return false;
        }
        if (condition.has("AND")) {
            for (JsonElement requirement : condition.getAsJsonArray("AND")) {
                if (!conditionMatches(requirement.getAsJsonObject(), properties)) {
                    return false;
                }
            }
            return true;
        }
        for (Map.Entry<String, JsonElement> requirement : condition.entrySet()) {
            // A side the state leaves out is off.
            String actual = properties.getOrDefault(requirement.getKey(), "false");
            boolean anyAllowed = false;
            for (String allowed : requirement.getValue().getAsString().split("\\|")) {
                anyAllowed |= allowed.equals(actual);
            }
            if (!anyAllowed) {
                return false;
            }
        }
        return true;
    }

    static JsonObject firstModel(JsonElement models) {
        if (models.isJsonArray()) {
            JsonArray choices = models.getAsJsonArray();
            return choices.isEmpty() ? null : choices.get(0).getAsJsonObject();
        }
        return models.getAsJsonObject();
    }

    static String assetPath(String resource, String folder, String extension) {
        int separator = resource.indexOf(':');
        String namespace = separator < 0 ? DEFAULT_NAMESPACE : resource.substring(0, separator);
        String path = separator < 0 ? resource : resource.substring(separator + 1);
        return "assets/" + namespace + "/" + folder + "/" + path + extension;
    }

    JsonObject readJson(String path) throws IOException {
        return assets.readJson(path);
    }

    BufferedImage readImage(String path) throws IOException {
        return assets.readImage(path);
    }

    /**
     * A block model with inherited texture bindings resolved.
     */
    record ModelDefinition(Map<String, String> textures, JsonArray elements) {
    }

    record BlockStateId(String namespace, String name, Map<String, String> properties) {
        boolean invisible() {
            return DEFAULT_NAMESPACE.equals(namespace) && StudioAssets.INVISIBLE.contains(name);
        }

        static BlockStateId parse(String blockState) {
            int propertiesStart = blockState.indexOf('[');
            String id = propertiesStart < 0 ? blockState : blockState.substring(0, propertiesStart);
            int separator = id.indexOf(':');
            String namespace = separator < 0 ? DEFAULT_NAMESPACE : id.substring(0, separator);
            String name = separator < 0 ? id : id.substring(separator + 1);
            Map<String, String> properties = new HashMap<>();
            if (propertiesStart >= 0) {
                String body = blockState.substring(propertiesStart + 1, blockState.length() - 1);
                for (String pair : body.split(",")) {
                    String[] keyValue = pair.split("=", 2);
                    if (keyValue.length == 2) {
                        properties.put(keyValue[0], keyValue[1]);
                    }
                }
            }
            return new BlockStateId(namespace, name, properties);
        }
    }

    // Biome tinted textures keep their grey pixels, because the biome colour changes from column to column.
    // See-through pixels get a darker shade of the average colour, and the opaque mask remembers which they were.
    // Textures with partly see-through pixels, like stained glass, ice and water, keep each pixel's alpha too.
    record BlockTexture(int width, int height, int[] pixels, boolean[] opaque, int[] alphas, int averageColor,
                        BiomeTint biomeTint) {
        private static final double GAP_SHADE = 0.55D;
        private static final int FULL_ALPHA = 255;

        // Animated textures stack their frames vertically, so only the first square frame is used.
        static BlockTexture fromImage(BufferedImage image, int fixedTint, BiomeTint biomeTint) {
            return fromPixels(image, image.getWidth(), Math.min(image.getWidth(), image.getHeight()), fixedTint, biomeTint);
        }

        private static BlockTexture fromPixels(BufferedImage image, int width, int height, int fixedTint, BiomeTint biomeTint) {
            int[] pixels = new int[width * height];
            boolean[] opaque = new boolean[pixels.length];
            int[] alphas = new int[pixels.length];
            boolean translucent = false;
            long red = 0;
            long green = 0;
            long blue = 0;
            int opaqueCount = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = image.getRGB(x, y);
                    int index = y * width + x;
                    int alpha = argb >>> 24;
                    alphas[index] = alpha;
                    if (alpha == 0) {
                        continue;
                    }
                    translucent |= alpha < FULL_ALPHA;
                    int color = multiply(argb & 0xFFFFFF, fixedTint);
                    pixels[index] = color;
                    opaque[index] = true;
                    red += (color >>> 16) & 0xFF;
                    green += (color >>> 8) & 0xFF;
                    blue += color & 0xFF;
                    opaqueCount++;
                }
            }
            if (opaqueCount == 0) {
                throw new IllegalArgumentException("Texture has no visible pixels");
            }
            int average = (int) (red / opaqueCount) << 16 | (int) (green / opaqueCount) << 8 | (int) (blue / opaqueCount);
            int gapColor = BlockPreviewColors.shade(average, GAP_SHADE);
            for (int index = 0; index < pixels.length; index++) {
                if (!opaque[index]) {
                    pixels[index] = gapColor;
                }
            }
            return new BlockTexture(width, height, pixels, opaque, translucent ? alphas : null, average, biomeTint);
        }

        boolean isTranslucent() {
            return alphas != null;
        }

        boolean isFullyOpaque() {
            if (isTranslucent()) {
                return false;
            }
            for (boolean pixelOpaque : opaque) {
                if (!pixelOpaque) {
                    return false;
                }
            }
            return true;
        }

        BlockTexture tinted(int tint) {
            int[] tintedPixels = new int[pixels.length];
            for (int index = 0; index < pixels.length; index++) {
                tintedPixels[index] = multiply(pixels[index], tint);
            }
            return new BlockTexture(width, height, tintedPixels, opaque, alphas, multiply(averageColor, tint), null);
        }

        // The GPU multiplies the texture by the tint in floating point and rounds back to 8 bits per channel.
        static int multiply(int color, int tint) {
            return multiplyChannel(color, tint, 16) << 16 | multiplyChannel(color, tint, 8) << 8 | multiplyChannel(color, tint, 0);
        }

        private static int multiplyChannel(int color, int tint, int shift) {
            return (((color >>> shift) & 0xFF) * ((tint >>> shift) & 0xFF) + 127) / 255;
        }
    }
}
