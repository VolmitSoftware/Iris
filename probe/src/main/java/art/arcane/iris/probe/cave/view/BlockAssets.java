package art.arcane.iris.probe.cave.view;

import art.arcane.iris.probe.cave.CaveBlocks;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import com.google.gson.internal.Streams;
import com.google.gson.stream.JsonReader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Block shapes and textures read from a Minecraft client jar. */
final class BlockAssets implements AutoCloseable {
    private static final String ROOT = "assets/minecraft/";
    private static final int GRASS = 0x79C05A;
    private static final int FOLIAGE = 0x59AE30;
    private static final BlockTexture MISSING = BlockTexture.plain(0xF800F8);
    private static final String[] FACES = {"down", "up", "north", "south", "west", "east"};
    /** Values a block takes for the properties its state leaves out. */
    private static final Map<String, String> DEFAULTS = Map.ofEntries(Map.entry("type", "bottom"), Map.entry("axis", "y"),
            Map.entry("shape", "straight"), Map.entry("thickness", "tip"),
            Map.entry("vertical_direction", "up"), Map.entry("face", "wall"), Map.entry("tilt", "none"), Map.entry("layers", "1"),
            Map.entry("candles", "1"), Map.entry("pickles", "1"), Map.entry("flower_amount", "1"), Map.entry("segment_amount", "1"),
            Map.entry("age", "0"), Map.entry("leaves", "none"), Map.entry("level", "0"), Map.entry("sculk_sensor_phase", "inactive"));

    record Weighted(BlockShape shape, int weight) {
    }

    private final ZipFile jar;
    private final Map<String, JsonObject> models = new HashMap<>();
    private final Map<String, BlockTexture> textures = new HashMap<>();
    private final Map<String, List<Weighted>> shapes = new HashMap<>();
    private final SortedSet<String> unmodelled = new TreeSet<>();

    BlockAssets(Path jar) throws IOException {
        this.jar = new ZipFile(jar.toFile());
    }

    /** Every look of a state. Blocks such as stone have several, picked by position. */
    synchronized List<Weighted> shapes(CaveBlocks.Block block) {
        return shapes.computeIfAbsent(block.state(), (String ignored) -> read(block));
    }

    /** Blocks drawn as a plain box because the jar has no model for them. */
    synchronized SortedSet<String> unmodelled() {
        return new TreeSet<>(unmodelled);
    }

    synchronized BlockTexture texture(String name) {
        return textures.computeIfAbsent(name.substring(name.indexOf(':') + 1), this::readTexture);
    }

    private BlockTexture readTexture(String name) {
        ZipEntry entry = jar.getEntry(ROOT + "textures/" + name + ".png");
        if (entry == null) {
            return MISSING;
        }
        try (InputStream input = jar.getInputStream(entry)) {
            BufferedImage image = ImageIO.read(input);
            return BlockTexture.of(image);
        } catch (IOException failure) {
            throw new UncheckedIOException("Unreadable texture " + name, failure);
        }
    }

    private List<Weighted> read(CaveBlocks.Block block) {
        if (block.kind() == CaveBlocks.Kind.AIR || block.name().equals("water") || block.name().equals("lava") || block.name().equals("light")) {
            return List.of(new Weighted(BlockShape.EMPTY, 1));
        }
        JsonObject definition = json("blockstates/" + block.name());
        if (definition != null) {
            List<Weighted> found = definition.has("variants") ? variants(block, definition.getAsJsonObject("variants"))
                    : List.of(new Weighted(new BlockShape(parts(block, definition.getAsJsonArray("multipart"))), 1));
            if (found.stream().anyMatch((Weighted shape) -> shape.shape().quads.length > 0)) {
                return found;
            }
        }
        unmodelled.add(block.name());
        return List.of(new Weighted(box(block), 1));
    }

    private BlockShape box(CaveBlocks.Block block) {
        BlockTexture texture = texture("block/" + block.name());
        JsonObject model = model("block/" + block.name());
        if (texture == MISSING && model.has("textures") && model.getAsJsonObject("textures").has("particle")) {
            texture = texture(sprite(model.getAsJsonObject("textures"), "#particle"));
        }
        List<BlockQuad> quads = new ArrayList<>();
        double inset = block.kind() == CaveBlocks.Kind.DECOR ? 4D : 0D;
        double[] from = {inset, 0D, inset};
        double[] to = {16D - inset, 16D - 2D * inset, 16D - inset};
        for (int face = 0; face < 6; face++) {
            quads.add(quad(from, to, face, defaultUv(from, to, face), 0, texture, -1, false));
        }
        return new BlockShape(quads);
    }

    private List<Weighted> variants(CaveBlocks.Block block, JsonObject variants) {
        JsonElement best = null;
        int bestScore = -1;
        for (Map.Entry<String, JsonElement> variant : variants.entrySet()) {
            int score = score(block, variant.getKey());
            if (score > bestScore) {
                bestScore = score;
                best = variant.getValue();
            }
        }
        if (best == null) {
            return List.of();
        }
        List<Weighted> shapes = new ArrayList<>();
        for (JsonElement choice : best.isJsonArray() ? best.getAsJsonArray() : array(best)) {
            JsonObject variant = choice.getAsJsonObject();
            shapes.add(new Weighted(new BlockShape(place(block, variant)), variant.has("weight") ? variant.get("weight").getAsInt() : 1));
        }
        return shapes;
    }

    private static JsonArray array(JsonElement element) {
        JsonArray array = new JsonArray(1);
        array.add(element);
        return array;
    }

    private static int score(CaveBlocks.Block block, String variant) {
        int score = 0;
        for (String condition : variant.isEmpty() ? new String[0] : variant.split(",")) {
            int equals = condition.indexOf('=');
            String property = condition.substring(0, equals);
            String value = condition.substring(equals + 1);
            String actual = block.properties().get(property);
            if (actual == null) {
                score += value.equals(missing(block, property)) ? 1 : 0;
            } else if (!actual.equals(value)) {
                return -1;
            }
        }
        return score;
    }

    private static String missing(CaveBlocks.Block block, String property) {
        String name = block.name();
        boolean crystal = name.endsWith("_bud") || name.endsWith("_cluster") || name.equals("ice_crystal");
        return switch (property) {
            case "facing" -> crystal ? "up" : "north";
            case "half" -> block.kind() == CaveBlocks.Kind.DECOR ? "lower" : "bottom";
            case "lit" -> name.endsWith("campfire") || name.startsWith("redstone_") && name.endsWith("torch") ? "true" : "false";
            case "tip" -> "true";
            case "down", "up", "north", "south", "west", "east" -> name.endsWith("_mushroom_block") || name.equals("mushroom_stem")
                    || name.endsWith("_wall") && property.equals("up") ? "true" : name.endsWith("_wall") ? "none" : "false";
            default -> DEFAULTS.getOrDefault(property, "false");
        };
    }

    private List<BlockQuad> parts(CaveBlocks.Block block, JsonArray multipart) {
        List<BlockQuad> quads = new ArrayList<>();
        for (JsonElement element : multipart) {
            JsonObject part = element.getAsJsonObject();
            if (part.has("when") && !holds(block, part.getAsJsonObject("when"))) {
                continue;
            }
            JsonElement apply = part.get("apply");
            quads.addAll(place(block, (apply.isJsonArray() ? apply.getAsJsonArray().get(0) : apply).getAsJsonObject()));
        }
        return quads;
    }

    private static boolean holds(CaveBlocks.Block block, JsonObject when) {
        if (when.has("OR")) {
            for (JsonElement option : when.getAsJsonArray("OR")) {
                if (holds(block, option.getAsJsonObject())) {
                    return true;
                }
            }
            return false;
        }
        if (when.has("AND")) {
            for (JsonElement option : when.getAsJsonArray("AND")) {
                if (!holds(block, option.getAsJsonObject())) {
                    return false;
                }
            }
            return true;
        }
        for (Map.Entry<String, JsonElement> condition : when.entrySet()) {
            String actual = block.property(condition.getKey(), missing(block, condition.getKey()));
            if (!Arrays.asList(condition.getValue().getAsString().split("\\|")).contains(actual)) {
                return false;
            }
        }
        return true;
    }

    private List<BlockQuad> place(CaveBlocks.Block block, JsonObject variant) {
        JsonObject model = model(variant.get("model").getAsString());
        JsonObject names = model.has("textures") ? model.getAsJsonObject("textures") : new JsonObject();
        List<BlockQuad> quads = new ArrayList<>();
        if (!model.has("elements")) {
            return quads;
        }
        int turnX = degrees(variant, "x");
        int turnY = degrees(variant, "y");
        int turnZ = degrees(variant, "z");
        boolean locked = variant.has("uvlock") && variant.get("uvlock").getAsBoolean();
        for (JsonElement entry : model.getAsJsonArray("elements")) {
            JsonObject element = entry.getAsJsonObject();
            double[] from = numbers(element.getAsJsonArray("from"));
            double[] to = numbers(element.getAsJsonArray("to"));
            boolean flat = element.has("shade_direction_override") || element.has("shade") && !element.get("shade").getAsBoolean();
            for (Map.Entry<String, JsonElement> side : element.getAsJsonObject("faces").entrySet()) {
                int face = Arrays.asList(FACES).indexOf(side.getKey());
                JsonObject drawn = side.getValue().getAsJsonObject();
                double[] uv = drawn.has("uv") ? numbers(drawn.getAsJsonArray("uv")) : defaultUv(from, to, face);
                int tint = drawn.has("tintindex") ? tint(block.name(), drawn.get("tintindex").getAsInt()) : -1;
                BlockQuad quad = quad(from, to, face, uv, degrees(drawn, "rotation"), texture(sprite(names, drawn.get("texture").getAsString())), tint, flat);
                if (element.has("rotation")) {
                    quad = tilt(quad, element.getAsJsonObject("rotation"));
                }
                quad = turn(quad, turnX, turnY, turnZ);
                quads.add(locked ? lock(quad) : quad);
            }
        }
        return quads;
    }

    private static int degrees(JsonObject json, String property) {
        return json.has(property) ? json.get(property).getAsInt() : 0;
    }

    /** Corners as seen from the front: top left, then the edges to the right and down. */
    private static BlockQuad quad(double[] from, double[] to, int face, double[] uv, int rotation, BlockTexture texture, int tint, boolean flat) {
        double[] a = {from[0] / 16D, from[1] / 16D, from[2] / 16D};
        double[] b = {to[0] / 16D, to[1] / 16D, to[2] / 16D};
        double x = b[0] - a[0];
        double y = b[1] - a[1];
        double z = b[2] - a[2];
        double[][] frame = switch (face) {
            case 0 -> new double[][]{{a[0], a[1], b[2]}, {x, 0D, 0D}, {0D, 0D, -z}, {0D, -1D, 0D}};
            case 1 -> new double[][]{{a[0], b[1], a[2]}, {x, 0D, 0D}, {0D, 0D, z}, {0D, 1D, 0D}};
            case 2 -> new double[][]{{b[0], b[1], a[2]}, {-x, 0D, 0D}, {0D, -y, 0D}, {0D, 0D, -1D}};
            case 3 -> new double[][]{{a[0], b[1], b[2]}, {x, 0D, 0D}, {0D, -y, 0D}, {0D, 0D, 1D}};
            case 4 -> new double[][]{{a[0], b[1], a[2]}, {0D, 0D, z}, {0D, -y, 0D}, {-1D, 0D, 0D}};
            default -> new double[][]{{b[0], b[1], b[2]}, {0D, 0D, -z}, {0D, -y, 0D}, {1D, 0D, 0D}};
        };
        double[][] corners = {{uv[0], uv[1]}, {uv[2], uv[1]}, {uv[2], uv[3]}, {uv[0], uv[3]}};
        int shift = rotation / 90;
        double[] topLeft = corners[(4 - shift) % 4];
        double[] topRight = corners[(5 - shift) % 4];
        double[] bottomLeft = corners[(7 - shift) % 4];
        return new BlockQuad(frame[0], frame[1], frame[2], frame[3], new double[]{topLeft[0] / 16D, topLeft[1] / 16D, topRight[0] / 16D,
                topRight[1] / 16D, bottomLeft[0] / 16D, bottomLeft[1] / 16D}, texture, tint, flat);
    }

    private static double[] defaultUv(double[] from, double[] to, int face) {
        return switch (face) {
            case 0 -> new double[]{from[0], 16D - to[2], to[0], 16D - from[2]};
            case 1 -> new double[]{from[0], from[2], to[0], to[2]};
            case 2 -> new double[]{16D - to[0], 16D - to[1], 16D - from[0], 16D - from[1]};
            case 3 -> new double[]{from[0], 16D - to[1], to[0], 16D - from[1]};
            case 4 -> new double[]{from[2], 16D - to[1], to[2], 16D - from[1]};
            default -> new double[]{16D - to[2], 16D - to[1], 16D - from[2], 16D - from[1]};
        };
    }

    private static BlockQuad tilt(BlockQuad quad, JsonObject rotation) {
        double[] pivot = numbers(rotation.getAsJsonArray("origin"));
        for (int axis = 0; axis < 3; axis++) {
            pivot[axis] /= 16D;
        }
        double[] angles = new double[3];
        if (rotation.has("axis")) {
            angles["xyz".indexOf(rotation.get("axis").getAsString())] = rotation.get("angle").getAsDouble();
        } else {
            for (int axis = 0; axis < 3; axis++) {
                String name = "xyz".substring(axis, axis + 1);
                angles[axis] = rotation.has(name) ? rotation.get(name).getAsDouble() : 0D;
            }
        }
        boolean rescale = rotation.has("rescale") && rotation.get("rescale").getAsBoolean();
        BlockQuad turned = quad;
        for (int axis = 0; axis < 3; axis++) {
            if (angles[axis] == 0D) {
                continue;
            }
            double angle = Math.toRadians(angles[axis]);
            double scale = rescale ? 1D / Math.cos(angle) : 1D;
            turned = new BlockQuad(around(turned.origin(), pivot, axis, angle, scale), around(turned.right(), new double[3], axis, angle, scale),
                    around(turned.down(), new double[3], axis, angle, scale), around(turned.normal(), new double[3], axis, angle, 1D),
                    turned.uv(), turned.texture(), turned.tint(), turned.flat());
        }
        return turned;
    }

    private static BlockQuad turn(BlockQuad quad, int x, int y, int z) {
        double[] middle = {0.5D, 0.5D, 0.5D};
        int[] degrees = {-x, -y, -z};
        BlockQuad turned = quad;
        for (int axis : new int[]{0, 1, 2}) {
            if (degrees[axis] == 0) {
                continue;
            }
            double angle = Math.toRadians(degrees[axis]);
            turned = new BlockQuad(around(turned.origin(), middle, axis, angle, 1D), around(turned.right(), new double[3], axis, angle, 1D),
                    around(turned.down(), new double[3], axis, angle, 1D), around(turned.normal(), new double[3], axis, angle, 1D),
                    turned.uv(), turned.texture(), turned.tint(), turned.flat());
        }
        return turned;
    }

    /** A right-handed rotation about one axis, stretching the other two by {@code scale}. */
    static double[] around(double[] point, double[] pivot, int axis, double angle, double scale) {
        int first = (axis + 1) % 3;
        int second = (axis + 2) % 3;
        double a = point[first] - pivot[first];
        double b = point[second] - pivot[second];
        double[] turned = point.clone();
        turned[first] = pivot[first] + (a * Math.cos(angle) - b * Math.sin(angle)) * scale;
        turned[second] = pivot[second] + (a * Math.sin(angle) + b * Math.cos(angle)) * scale;
        return turned;
    }

    /** Textures of a locked variant keep the world's grid instead of turning with the block. */
    private static BlockQuad lock(BlockQuad quad) {
        double[] uv = new double[6];
        double[][] corners = {{0D, 0D}, {1D, 0D}, {0D, 1D}};
        for (int corner = 0; corner < 3; corner++) {
            double[] point = new double[3];
            for (int axis = 0; axis < 3; axis++) {
                point[axis] = quad.origin()[axis] + corners[corner][0] * quad.right()[axis] + corners[corner][1] * quad.down()[axis];
            }
            double[] normal = quad.normal();
            boolean vertical = Math.abs(normal[1]) > 0.5D;
            uv[corner * 2] = vertical ? point[0] : Math.abs(normal[2]) > 0.5D ? normal[2] > 0D ? point[0] : 1D - point[0]
                    : normal[0] > 0D ? 1D - point[2] : point[2];
            uv[corner * 2 + 1] = !vertical ? 1D - point[1] : normal[1] > 0D ? point[2] : 1D - point[2];
        }
        return new BlockQuad(quad.origin(), quad.right(), quad.down(), quad.normal(), uv, quad.texture(), quad.tint(), quad.flat());
    }

    private JsonObject model(String name) {
        String path = name.substring(name.indexOf(':') + 1);
        JsonObject known = models.get(path);
        if (known != null) {
            return known;
        }
        JsonObject read = json("models/" + path);
        JsonObject model = new JsonObject();
        if (read != null) {
            JsonObject parent = read.has("parent") ? model(read.get("parent").getAsString()) : new JsonObject();
            JsonObject names = new JsonObject();
            for (JsonObject source : List.of(parent, read)) {
                if (source.has("textures")) {
                    source.getAsJsonObject("textures").entrySet().forEach((Map.Entry<String, JsonElement> entry) -> names.add(entry.getKey(), entry.getValue()));
                }
                if (source.has("elements")) {
                    model.add("elements", source.get("elements"));
                }
            }
            model.add("textures", names);
        }
        models.put(path, model);
        return model;
    }

    private static String sprite(JsonObject names, String reference) {
        String name = reference;
        for (int hop = 0; hop < 16 && name.startsWith("#"); hop++) {
            JsonElement next = names.get(name.substring(1));
            if (next == null) {
                return "missing";
            }
            name = next.isJsonObject() ? next.getAsJsonObject().get("sprite").getAsString() : next.getAsString();
        }
        return name;
    }

    private JsonObject json(String name) {
        ZipEntry entry = jar.getEntry(ROOT + name + ".json");
        if (entry == null) {
            return null;
        }
        try (JsonReader reader = new JsonReader(new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8))) {
            reader.setStrictness(Strictness.LENIENT);
            return Streams.parse(reader).getAsJsonObject();
        } catch (IOException failure) {
            throw new UncheckedIOException("Unreadable asset " + name, failure);
        }
    }

    private static double[] numbers(JsonArray array) {
        double[] numbers = new double[array.size()];
        for (int index = 0; index < numbers.length; index++) {
            numbers[index] = array.get(index).getAsDouble();
        }
        return numbers;
    }

    private static int tint(String name, int index) {
        if (name.endsWith("_leaves") || name.equals("vine")) {
            return switch (name) {
                case "birch_leaves" -> 0x80A755;
                case "spruce_leaves" -> 0x619961;
                default -> FOLIAGE;
            };
        }
        return switch (name) {
            case "lily_pad" -> 0x208030;
            case "leaf_litter" -> 0xA17448;
            case "redstone_wire" -> 0x4B0000;
            case "pink_petals", "wildflowers" -> index == 0 ? -1 : GRASS;
            default -> GRASS;
        };
    }

    @Override
    public void close() throws IOException {
        jar.close();
    }
}
