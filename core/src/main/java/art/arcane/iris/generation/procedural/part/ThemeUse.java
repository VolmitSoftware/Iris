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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.built.BuildRole;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What a theme can change about a recipe.
 *
 * @param roles      the roles it takes a theme's materials for
 * @param params     the params a theme may set
 * @param built      whether it has built parts, which take a theme's materials for the roles of {@link BuildRole} too
 * @param asksForOne whether any condition in it asks for a theme
 */
record ThemeUse(Set<String> roles, Set<String> params, boolean built, boolean asksForOne) {
    static ThemeUse of(ProceduralObject recipe, Gson gson) {
        Set<String> roles = new HashSet<>();
        recipe.materials().stream().filter(Objects::nonNull).forEach(material -> roles.add(material.themeRole()));
        Stream.concat(recipe.decorations().stream(), recipe.wear() == null ? Stream.empty() : recipe.wear().overgrowth().stream())
                .filter(decoration -> decoration != null && !decoration.takes().isBlank()).forEach(decoration -> roles.add(decoration.takes()));
        Set<String> params = new HashSet<>();
        recipe.params().stream().filter(Objects::nonNull).forEach(param -> params.add(param.name()));
        return new ThemeUse(roles, params, recipe.hasBuiltParts(), asksForTheme(gson.toJsonTree(recipe)));
    }

    /** Every setting that asks for a theme is a condition, and every condition is written as {@code when}. */
    private static boolean asksForTheme(JsonElement settings) {
        if (settings instanceof JsonArray list) {
            for (JsonElement entry : list) {
                if (asksForTheme(entry)) {
                    return true;
                }
            }
            return false;
        }
        if (!(settings instanceof JsonObject object)) {
            return false;
        }
        if (object.get("when") instanceof JsonObject condition && condition.get("theme") != null && !condition.get("theme").getAsString().isBlank()) {
            return true;
        }
        for (Map.Entry<String, JsonElement> setting : object.entrySet()) {
            if (asksForTheme(setting.getValue())) {
                return true;
            }
        }
        return false;
    }

    ThemeUse and(ThemeUse other) {
        Set<String> allRoles = new HashSet<>(roles);
        allRoles.addAll(other.roles);
        Set<String> allParams = new HashSet<>(params);
        allParams.addAll(other.params);
        return new ThemeUse(allRoles, allParams, built || other.built, asksForOne || other.asksForOne);
    }

    boolean isChangedBy(ProceduralTheme theme) {
        return asksForOne
                || theme.params().stream().anyMatch(set -> set != null && params.contains(set.name()))
                || theme.materials().stream().anyMatch(material -> material != null
                && (roles.contains(material.role()) || built && BuildRole.of(material.role()) != null));
    }
}
