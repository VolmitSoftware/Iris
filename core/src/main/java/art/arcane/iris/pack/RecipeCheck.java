package art.arcane.iris.pack;

import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.generation.procedural.part.ClusterLayout;
import art.arcane.iris.generation.procedural.part.DecorationSpot;
import art.arcane.iris.generation.procedural.part.PartCluster;
import art.arcane.iris.generation.procedural.part.ProceduralChoice;
import art.arcane.iris.generation.procedural.part.ProceduralDecoration;
import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralParam;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ShapeSizeCheck;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** Checks that everything a recipe names is there and every part can grow, saying where in the recipe it is not so. */
final class RecipeCheck {
    private static final Gson PLAIN = new Gson();
    /** Conditions name a param too, but as a string of their own instead of inside a value. */
    private static final String CONDITION = "when";

    private final ProceduralObject recipe;
    private final Set<String> roles = new LinkedHashSet<>();
    private final Set<String> params = new LinkedHashSet<>();
    private final Set<String> themes = new LinkedHashSet<>();

    RecipeCheck(ProceduralObject recipe) {
        this.recipe = recipe;
    }

    /** Throws an {@link IllegalArgumentException} that says what is wrong first. */
    void run() {
        RecipeLimits limits = RecipeLimits.check(recipe);
        materials();
        builtRoles();
        params();
        themes();
        require(recipe.warps().size() <= PackLimits.MAX_PROCEDURAL_WARPS, "too many warps");
        for (int i = 0; i < recipe.warps().size(); i++) {
            var warp = recipe.warps().get(i);
            require(warp != null && warp.noise() != null && warp.x() != null && warp.y() != null && warp.z() != null && warp.fade() != null,
                    "warps[" + i + "] has an empty setting");
            require(warp.mode() != null && warp.amount() != null && warp.span() != null, "warps[" + i + "] needs a modifier");
            var mask = warp.mask();
            if (mask != null) {
                require(mask.region() != null && mask.bottom() <= mask.top(), "warps[" + i + "]: invalid mask or inverted height range");
                require(mask.validStencil(), "warps[" + i + "]: paint rows need 0 or 1, equal lengths and at most " + PackLimits.MAX_PROCEDURAL_REACH + " rows and columns");
                for (String role : mask.on()) require(roles.contains(role), "warps[" + i + "]: unknown mask role " + role);
            }
        }
        require(!recipe.parts().isEmpty(), "parts is empty");
        // Only an unknown name needs its full JSON path, including the position inside
        // a range or curve. Valid recipes never need a second tree of all their settings.
        if (!limits.namesKnown(params, themes)) {
            namesInValues(PLAIN.toJsonTree(recipe.materials()), "materials");
            namesInValues(PLAIN.toJsonTree(recipe.themes()), "themes");
            namesInValues(PLAIN.toJsonTree(recipe.parts()), "parts");
            namesInValues(PLAIN.toJsonTree(recipe.sink()), "sink");
            namesInValues(PLAIN.toJsonTree(recipe.warps()), "warps");
            namesInValues(PLAIN.toJsonTree(recipe.wear()), "wear");
            namesInValues(PLAIN.toJsonTree(recipe.decorations()), "decorations");
        }
        for (int index = 0; index < recipe.parts().size(); index++) {
            part(recipe.parts().get(index), "parts[" + index + "]", 0, false);
        }
        require(recipe.rootRole() == null || roles.contains(recipe.rootRole()), "unknown rootRole " + recipe.rootRole());
        require(recipe.rootRole() == null || recipe.hasBuiltParts() || paints(recipe.rootRole()), "rootRole " + recipe.rootRole() + ": no part has that role");
        require(recipe.canopyRole() == null || roles.contains(recipe.canopyRole()), "unknown canopyRole " + recipe.canopyRole());
        for (int index = 0; index < recipe.decorations().size(); index++) {
            ProceduralDecoration decoration = recipe.decorations().get(index);
            require(decoration != null, "decorations[" + index + "] is empty");
            for (String role : decoration.on()) {
                require(roles.contains(role), "decorations[" + index + "]: unknown role " + role);
            }
            groundRadius(decoration, "decorations[" + index + "]");
        }
        List<ProceduralDecoration> overgrowth = recipe.wear() == null ? List.of() : recipe.wear().overgrowth();
        for (int index = 0; index < overgrowth.size(); index++) {
            groundRadius(overgrowth.get(index), "wear.overgrowth[" + index + "]");
        }
    }

    private static void groundRadius(ProceduralDecoration decoration, String path) {
        require(decoration == null || decoration.at() != DecorationSpot.GROUND
                        || decoration.radius().within(Double.NEGATIVE_INFINITY, PackLimits.MAX_PROCEDURAL_GROUND_RADIUS),
                path + ": radius must be at most " + PackLimits.MAX_PROCEDURAL_GROUND_RADIUS);
    }

    /** Whether any part places blocks of the role, its own or the one a part at the root has without naming any. */
    private boolean paints(String role) {
        return recipe.parts().stream().anyMatch(root -> root.role() == null && role.equals(recipe.defaultRole())
                || ProceduralPart.withAllInside(root).stream().anyMatch(part -> role.equals(roleOf(part)) || part.hand() != null && part.hand().roles().containsValue(role)));
    }

    /** The role a part names, or the one placed objects have without naming any; null when it takes its parent's. */
    private static String roleOf(ProceduralPart part) {
        return part.role() == null && part.object() != null ? "object" : part.role();
    }

    private void materials() {
        require(!recipe.materials().isEmpty(), "materials is empty");
        for (ProceduralMaterial material : recipe.materials()) {
            require(material != null && !material.role().isBlank() && roles.add(material.role()), "invalid or duplicate material role");
        }
    }

    /** Built parts paint with roles of their own, whether the recipe has materials for them or not. */
    private void builtRoles() {
        if (recipe.hasBuiltParts()) {
            for (BuildRole role : BuildRole.values()) {
                roles.add(role.key());
            }
        }
    }

    private void params() {
        for (int index = 0; index < recipe.params().size(); index++) {
            ProceduralParam param = recipe.params().get(index);
            String path = "params[" + index + "]";
            require(param != null && !param.name().isBlank(), path + " needs a name");
            require(param.formula() == null || param.formula().valid(), path + ": invalid formula or Pick limits");
            for (String used : param.references()) {
                require(params.contains(used), path + ": " + param.name() + " uses " + used + ", which is not listed before it");
            }
            require(params.add(param.name()), path + ": there are two params named " + param.name());
        }
    }

    private void themes() {
        Set<String> replaceable = new HashSet<>(roles);
        recipe.materials().forEach(material -> replaceable.add(material.themeRole()));
        Stream.concat(recipe.decorations().stream(), recipe.wear() == null ? Stream.empty() : recipe.wear().overgrowth().stream())
                .filter(Objects::nonNull).forEach(decoration -> replaceable.add(decoration.takes()));
        for (int index = 0; index < recipe.themes().size(); index++) {
            ProceduralTheme theme = recipe.themes().get(index);
            String path = "themes[" + index + "]";
            require(theme != null && !theme.materials().isEmpty(), path + " needs materials");
            Set<String> replaced = new HashSet<>();
            for (ProceduralMaterial material : theme.materials()) {
                require(material != null, path + " has an empty material");
                // Buildings share themes, which cover roles only some of them have.
                require(recipe.hasBuiltParts() || replaceable.contains(material.role()), path + ": no material has the role " + material.role());
                require(replaced.add(material.role()), path + ": two materials have the role " + material.role());
            }
            for (ProceduralParam set : theme.params()) {
                require(set != null && !set.name().isBlank(), path + ": a param needs a name");
                require(recipe.hasBuiltParts() || params.contains(set.name()), path + ": unknown param " + set.name());
                require(set.formula() == null || set.formula().valid(), path + ": invalid theme formula");
                require(set.references().isEmpty(), path + ": the value of " + set.name() + " may not use other params");
            }
            require(theme.name().isBlank() || themes.add(theme.name()), path + ": there are two themes named " + theme.name());
        }
    }

    /** Every param and theme the settings below {@code json} name has to be one of the recipe's. */
    private void namesInValues(JsonElement json, String path) {
        if (json instanceof JsonArray list) {
            for (int index = 0; index < list.size(); index++) {
                namesInValues(list.get(index), path + "[" + index + "]");
            }
        } else if (json instanceof JsonObject object) {
            requireKnown(object.get("param"), params, "param", path);
            if (path.endsWith("." + CONDITION)) {
                requireKnown(object.get("theme"), themes, "theme", path);
            }
            for (Map.Entry<String, JsonElement> setting : object.entrySet()) {
                namesInValues(setting.getValue(), path + "." + setting.getKey());
            }
        }
    }

    private static void requireKnown(JsonElement name, Set<String> known, String kind, String path) {
        if (name != null && name.isJsonPrimitive() && !name.getAsString().isBlank()) {
            require(known.contains(name.getAsString()), path + ": unknown " + kind + " " + name.getAsString());
        }
    }

    private void part(ProceduralPart part, String path, int depth, boolean mayBeEmpty) {
        require(part != null, path + " is empty");
        require(depth <= PackLimits.MAX_PROCEDURAL_PART_DEPTH, path + ": parts are nested deeper than " + PackLimits.MAX_PROCEDURAL_PART_DEPTH);
        List<String> shapes = part.shapes();
        require(shapes.size() <= 1, path + ": set only one of " + String.join(", ", shapes));
        require(mayBeEmpty || !shapes.isEmpty() || !part.children().isEmpty() || !part.anchor().isBlank(), path + " has no shape and no children");
        if (part.object() != null) {
            require(!part.object().place().isEmpty(), path + ".object: place is empty");
            var names = new java.util.HashSet<String>();
            for (var input : part.object().inputs()) {
                require(input != null && input.name() != null && !input.name().isBlank() && input.value() != null && names.add(input.name()),
                        path + ".object: invalid or duplicate generator input");
            }
            roles.add(roleOf(part));
        }
        require(part.role() == null || roles.contains(part.role()), path + ": unknown role " + part.role());
        ShapeSizeCheck.run(part, path);
        if (part.cluster() != null) {
            cluster(part.cluster(), path + ".cluster");
        }
        if (part.hand() != null) {
            part.hand().roles().forEach((setting, role) -> require(roles.contains(role), path + ".hand." + setting + ": unknown role " + role));
        }
        for (int index = 0; index < part.choose().size(); index++) {
            ProceduralChoice choice = part.choose().get(index);
            part(choice == null ? null : choice.part(), path + ".choose[" + index + "].part", depth + 1, true);
        }
        if (part.branches() != null || part.cluster() != null || part.colony() != null && part.colony().part() != null
                || part.hand() != null && part.hand().part() != null) {
            part(part.copied(), path + "." + shapes.getFirst() + ".part", depth + 1, false);
        }
        for (int index = 0; index < part.children().size(); index++) {
            part(part.children().get(index), path + ".children[" + index + "]", depth + 1, false);
        }
    }

    private void cluster(PartCluster cluster, String path) {
        if (cluster.on() != null && !cluster.on().isBlank()) {
            require(cluster.layout() == ClusterLayout.SURFACE, path + ": on needs the SURFACE layout");
            require(roles.contains(cluster.on()), path + ": unknown role " + cluster.on());
        }
        require(cluster.layout() != ClusterLayout.SURFACE || cluster.part() == null || cluster.part().at() == null,
                path + ".part: at has no use on a SURFACE layout, which picks its own spots");
    }

    private static void require(boolean holds, String message) {
        if (!holds) {
            throw new IllegalArgumentException(message);
        }
    }
}
