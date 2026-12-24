/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

import art.arcane.iris.probe.BlockTable;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * How Iris draws blocks, for the Studio data archive.
 */
public final class StudioShapes {
    private static final String RESOURCE = "/iris/studio/preview-models.json";
    private static final String VANILLA = "minecraft:";
    private static final int[] TINT_INDICES = {BlockTextures.NO_TINT_INDEX, 0, 1};
    private static final double PRECISION = 1e5D;
    /** One block of every way a blockstate turns or puts together its models. */
    private static final List<String> COMPARED = List.of("amethyst_cluster", "bell", "campfire", "chest", "cobblestone_wall", "cocoa",
            "end_rod", "glow_lichen", "grindstone", "hopper", "ice_crystal", "icicle", "iron_chain", "ladder", "lantern", "lever",
            "oak_door", "oak_fence", "oak_log", "oak_sign", "oak_stairs", "oak_trapdoor", "oak_wall_sign", "pointed_dripstone",
            "redstone_wire", "vine", "wall_torch", "white_bed");

    private StudioShapes() {
    }

    /** The blockstates and models of every block, by their path in a resource pack. */
    public static byte[] files() throws IOException {
        try (InputStream input = StudioShapes.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IOException("Missing " + RESOURCE);
            }
            return input.readAllBytes();
        }
    }

    /** The colours that a block's faces are multiplied with, by the tint index of the face. */
    public static JsonObject tints(BlockTable blocks) {
        JsonObject tints = new JsonObject();
        for (String name : blocks.names()) {
            JsonObject faces = new JsonObject();
            for (int index : TINT_INDICES) {
                JsonObject colors = colors(name.substring(VANILLA.length()), index, blocks.defaults(name), blocks.properties(name));
                if (!colors.isEmpty()) {
                    faces.add(Integer.toString(index), colors);
                }
            }
            if (!faces.isEmpty()) {
                tints.add(name.substring(VANILLA.length()), faces);
            }
        }
        return tints;
    }

    /** The colour of a tint by the state it belongs to, or nothing for a face that keeps its own colours. */
    private static JsonObject colors(String block, int index, Map<String, String> usual, Map<String, List<String>> properties) {
        int color = tint(block, index, usual);
        JsonObject colors = new JsonObject();
        for (Map.Entry<String, List<String>> property : properties.entrySet()) {
            Map<String, Integer> byValue = new LinkedHashMap<>();
            for (String value : property.getValue()) {
                byValue.put(property.getKey() + "=" + value, tint(block, index, with(usual, property.getKey(), value)));
            }
            if (Set.copyOf(byValue.values()).size() > 1) {
                if (!colors.isEmpty()) {
                    throw new IllegalStateException("The tint of " + block + " depends on two properties");
                }
                byValue.forEach(colors::addProperty);
            }
        }
        if (colors.isEmpty() && color != MinecraftBlockTints.NO_TINT) {
            colors.addProperty("", color);
        }
        return colors;
    }

    private static int tint(String block, int index, Map<String, String> state) {
        Optional<BiomeTint> biome = MinecraftBlockTints.biomeTint(block, index);
        return biome.map(tint -> new MinecraftBiomeColors().vanilla("minecraft:plains").colorAt(tint, 0, 0))
                .orElseGet(() -> MinecraftBlockTints.fixedTint(block, state, index));
    }

    private static Map<String, String> with(Map<String, String> state, String property, String value) {
        Map<String, String> changed = new LinkedHashMap<>(state);
        changed.put(property, value);
        return changed;
    }

    /** Every face of some blocks: its corner, both edges, where these lie in the texture and its light. */
    public static JsonArray golden(BlockTable blocks) throws IOException {
        BlockModelBuilder builder = new BlockModelBuilder(new BlockTextures(new StudioAssets(Map.of(), StudioShapes::plainTextures)));
        JsonArray golden = new JsonArray();
        for (String name : COMPARED) {
            for (Map<String, String> state : states(blocks, VANILLA + name)) {
                StringJoiner values = new StringJoiner(",", VANILLA + name + "[", "]");
                state.forEach((property, value) -> values.add(property + "=" + value));
                JsonArray faces = new JsonArray();
                for (BlockModel.Face face : builder.build(values.toString()).orElseThrow().faces()) {
                    faces.add(numbers(face));
                }
                JsonObject drawn = new JsonObject();
                drawn.addProperty("block", values.toString());
                drawn.add("faces", faces);
                golden.add(drawn);
            }
        }
        return golden;
    }

    /** The usual state turned every way, and each of these with every value of the other properties. */
    private static Set<Map<String, String>> states(BlockTable blocks, String name) {
        Map<String, String> usual = blocks.defaults(name);
        Map<String, List<String>> properties = blocks.properties(name);
        List<Map<String, String>> turned = new ArrayList<>(List.of(usual));
        for (String property : List.of("facing", "axis")) {
            for (String value : properties.getOrDefault(property, List.of())) {
                turned.add(with(usual, property, value));
            }
        }
        Set<Map<String, String>> states = new LinkedHashSet<>(turned);
        for (Map<String, String> state : turned) {
            properties.forEach((property, values) -> {
                if (!property.equals("waterlogged")) {
                    values.forEach(value -> states.add(with(state, property, value)));
                }
            });
        }
        return states;
    }

    private static JsonArray numbers(BlockModel.Face face) {
        BlockModel.TextureMapping mapping = face.mapping();
        JsonArray numbers = new JsonArray();
        for (Vec3 vector : List.of(face.origin(), face.edgeU(), face.edgeV())) {
            add(numbers, vector.x(), vector.y(), vector.z());
        }
        add(numbers, mapping.u(), mapping.v(), mapping.uAlongU(), mapping.vAlongU(), mapping.uAlongV(), mapping.vAlongV(), face.shade());
        return numbers;
    }

    private static void add(JsonArray numbers, double... values) {
        for (double value : values) {
            numbers.add(Math.round(value * PRECISION) / PRECISION);
        }
    }

    private static Map<String, byte[]> plainTextures() throws IOException {
        BufferedImage white = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream image = new ByteArrayOutputStream();
        ImageIO.write(white, "png", image);
        Map<String, byte[]> textures = new HashMap<>();
        for (Map.Entry<String, JsonElement> file : JsonParser.parseString(new String(files(), StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
            JsonObject model = file.getValue().getAsJsonObject();
            if (model.has("textures")) {
                model.getAsJsonObject("textures").asMap().values().forEach(texture -> name(textures, texture, image.toByteArray()));
            }
            if (model.has("elements")) {
                for (JsonElement element : model.getAsJsonArray("elements")) {
                    element.getAsJsonObject().getAsJsonObject("faces").asMap().values()
                            .forEach(face -> name(textures, face.getAsJsonObject().get("texture"), image.toByteArray()));
                }
            }
        }
        return textures;
    }

    private static void name(Map<String, byte[]> textures, JsonElement texture, byte[] image) {
        if (!texture.getAsString().startsWith("#")) {
            textures.put(BlockTextures.assetPath(texture.getAsString(), "textures", ".png"), image);
        }
    }
}
