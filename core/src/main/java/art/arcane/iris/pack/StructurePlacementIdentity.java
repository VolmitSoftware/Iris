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

package art.arcane.iris.pack;

import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static art.arcane.iris.pack.StructurePlacementSettingsRules.integerValue;

/**
 * Keeps structure placements distinguishable across a pack: placement ids must be unique, and placements
 * without one must not share the same grid and structures, since they would resolve to the same placement.
 */
final class StructurePlacementIdentity {
    private static final int DEFAULT_SALT = 165745296;
    private static final double DEFAULT_DENSITY = 0.02D;

    private final Map<String, String> placementIds = new HashMap<>();
    private final Map<String, String> anonymousGridIdentities = new HashMap<>();
    private final List<String> blockingErrors;

    StructurePlacementIdentity(List<String> blockingErrors) {
        this.blockingErrors = blockingErrors;
    }

    void register(String path, JSONObject placement) {
        Object rawPlacementId = placement.opt("placementId");
        if (rawPlacementId instanceof String placementId && !placementId.isBlank()) {
            String normalizedId = placementId.trim();
            String existing = placementIds.putIfAbsent(normalizedId, path);
            if (existing != null) {
                blockingErrors.add(path + ".placementId duplicates '" + normalizedId
                        + "' already declared by " + existing + ".");
            }
            return;
        }
        String gridIdentity = anonymousGridIdentity(placement);
        String existing = anonymousGridIdentities.putIfAbsent(gridIdentity, path);
        if (existing != null) {
            blockingErrors.add(path + " duplicates an anonymous placement grid already declared by "
                    + existing + "; give distinct placements unique placementId values.");
        }
    }

    private static String anonymousGridIdentity(JSONObject placement) {
        StringBuilder identity = new StringBuilder();
        appendIdentity(identity, placement.optString("distribution", "RANDOM_SPREAD"));
        appendIdentity(identity, integerValue(placement, "salt", DEFAULT_SALT));
        appendIdentity(identity, integerValue(placement, "spacing", StructurePlacementSettingsRules.DEFAULT_SPACING_CHUNKS));
        appendIdentity(identity, integerValue(placement, "separation", StructurePlacementSettingsRules.DEFAULT_SEPARATION_CHUNKS));
        Object rawDensity = placement.has("density") ? placement.opt("density") : DEFAULT_DENSITY;
        appendIdentity(identity, rawDensity instanceof Number number
                ? Double.doubleToLongBits(number.doubleValue()) : rawDensity);
        appendIdentity(identity, integerValue(placement, "ringCount", StructurePlacementSettingsRules.DEFAULT_RING_COUNT));
        appendIdentity(identity, integerValue(placement, "ringDistance", StructurePlacementSettingsRules.DEFAULT_RING_DISTANCE_CHUNKS));
        appendIdentity(identity, integerValue(placement, "ringSpread", StructurePlacementSettingsRules.DEFAULT_RING_SPREAD));
        appendIdentity(identity, integerValue(placement, "minHeight", StructurePlacementSettingsRules.DEFAULT_MIN_HEIGHT));
        appendIdentity(identity, integerValue(placement, "maxHeight", StructurePlacementSettingsRules.DEFAULT_MAX_HEIGHT));
        appendIdentity(identity, placement.opt("underground") instanceof Boolean underground && underground);
        appendIdentity(identity, placement.opt("underwater") instanceof Boolean underwater && underwater);
        if (placement.opt("allowWater") instanceof Boolean allowWater && allowWater) {
            appendIdentity(identity, "allowWater");
        }
        JSONArray structures = placement.optJSONArray("structures");
        if (structures != null && structures.length() > 0) {
            appendIdentity(identity, "iris");
            appendSorted(identity, irisStructures(structures));
        } else {
            appendIdentity(identity, "native");
            JSONArray nativeStructures = placement.optJSONArray("nativeStructures");
            if (nativeStructures != null) {
                appendSorted(identity, nativeSources(nativeStructures));
            }
        }
        return identity.toString();
    }

    private static List<String> irisStructures(JSONArray structures) {
        List<String> orderedStructures = new ArrayList<>(structures.length());
        for (int index = 0; index < structures.length(); index++) {
            orderedStructures.add(String.valueOf(structures.opt(index)));
        }
        return orderedStructures;
    }

    private static List<String> nativeSources(JSONArray nativeStructures) {
        List<String> orderedSources = new ArrayList<>(nativeStructures.length());
        for (int index = 0; index < nativeStructures.length(); index++) {
            JSONObject source = nativeStructures.optJSONObject(index);
            String sourceKey = source == null ? "null" : source.optString("structure", "");
            Integer weight = source == null ? null : integerValue(source, "weight", 1);
            orderedSources.add(sourceKey.length() + ":" + sourceKey + ":" + weight);
        }
        return orderedSources;
    }

    private static void appendSorted(StringBuilder identity, List<String> values) {
        values.sort(String::compareTo);
        for (String value : values) {
            appendIdentity(identity, value);
        }
    }

    private static void appendIdentity(StringBuilder identity, Object value) {
        String text = String.valueOf(value);
        identity.append(text.length()).append(':').append(text).append('|');
    }
}
