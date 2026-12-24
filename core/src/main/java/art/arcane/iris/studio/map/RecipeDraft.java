package art.arcane.iris.studio.map;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.pack.ProceduralObjectValidator;
import com.google.gson.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/** Keep the author's JSON, including snippets, optional fields and material rules, separate from loaded objects. */
final class RecipeDraft {
    /** The shapes that grow as they are, without naming anything first. */
    static final List<String> NEW_SHAPES = List.of("stem", "blob", "branches", "cluster", "colony", "field");
    private static final List<String> SHAPES = List.of("stem", "blob", "branches", "cluster", "colony", "field", "object",
            "box", "wall", "roof", "steps", "building", "choose");
    private static final String GROUP = "group";
    private static final Gson OUTPUT = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    final JsonObject json;
    final List<Part> parts = new ArrayList<>();

    static RecipeDraft read(Path pack, String key) throws IOException {
        if (key.isBlank() || !key.equals(ProceduralObjectCatalog.definitionPath("procedural/" + key)))
            throw new IOException("Invalid recipe path");
        Path folder = pack.resolve("procedural").toRealPath();
        Path file = folder.resolve(key + ".json").toRealPath();
        if (!file.startsWith(folder)) throw new IOException("Recipe is outside the procedural folder");
        return new RecipeDraft(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    RecipeDraft(JsonObject json) {
        this.json = json;
        index();
    }

    static ProceduralObject validate(JsonObject json, Gson gson) {
        var definition = gson.fromJson(json, ProceduralObject.class);
        ProceduralObjectValidator.validateRecipe(definition);
        return definition;
    }

    String output() {
        return OUTPUT.toJson(json) + "\n";
    }

    void export(Path target) throws IOException {
        Files.writeString(target, output(), StandardOpenOption.CREATE_NEW);
    }

    private void index() {
        parts.clear();
        var roots = json.getAsJsonArray("parts");
        if (roots == null || roots.isEmpty()) throw new IllegalArgumentException("Recipe has no root parts");
        for (int i = 0; i < roots.size(); i++) visit(roots.get(i).getAsJsonObject(), null, "parts[" + i + "]", i);
    }

    private void visit(JsonObject part, Part parent, String path, int index) {
        String kind = SHAPES.stream().filter(part::has).findFirst().orElse(GROUP);
        Part node = new Part(part, parent, path, index, kind);
        parts.add(node);
        if (part.get(kind) instanceof JsonObject shape && shape.has("part"))
            visit(shape.getAsJsonObject("part"), node, path + "." + kind + ".part", -1);
        if (part.get(kind) instanceof JsonArray choices) for (int i = 0; i < choices.size(); i++)
            visit(choices.get(i).getAsJsonObject().getAsJsonObject("part"), node, path + "." + kind + "[" + i + "].part", -1);
        JsonArray children = part.getAsJsonArray("children");
        if (children != null) for (int i = 0; i < children.size(); i++)
            visit(children.get(i).getAsJsonObject(), node, path + ".children[" + i + "]", i);
    }

    static final class Part {
        final JsonObject data;
        final Part parent;
        final String path;
        final int index;
        final String kind;

        Part(JsonObject data, Part parent, String path, int index, String kind) {
            this.data = data;
            this.parent = parent;
            this.path = path;
            this.index = index;
            this.kind = kind;
        }

        boolean contains(Part destination) {
            for (Part p = destination; p != null; p = p.parent) if (p == this) return true;
            return false;
        }

        @Override public String toString() {
            return (index < 0 ? "Copy · " : (index + 1) + "  ") + kind
                    + (data.has("role") ? " · " + data.get("role").getAsString() : "");
        }
    }

    void move(Part node, Part parent) {
        if (node.contains(parent)) throw new IllegalArgumentException("Cannot move a part inside itself");
        remove(node);
        append(parent, node.data);
    }

    void remove(Part node) {
        if (node.index < 0) throw new IllegalArgumentException("A group needs its copy");
        JsonObject owner = node.parent == null ? json : node.parent.data;
        String key = node.parent == null ? "parts" : "children";
        var list = owner.getAsJsonArray(key);
        if (node.parent == null && list.size() == 1) throw new IllegalArgumentException("Keep one root");
        list.remove(node.index);
        if (list.isEmpty()) owner.remove(key);
        index();
    }

    void append(Part parent, JsonObject data) {
        JsonObject owner = parent == null ? json : parent.data;
        String key = parent == null ? "parts" : "children";
        if (!owner.has(key)) owner.add(key, new JsonArray());
        owner.getAsJsonArray(key).add(data);
        index();
    }

    static JsonObject newPart(String kind) {
        JsonObject part = new JsonObject();
        JsonObject shape = new JsonObject();
        part.add(kind, shape);
        if (kind.equals("branches")) shape.add("part", newPart("stem"));
        if (kind.equals("cluster")) shape.add("part", newPart("blob"));
        return part;
    }
}
