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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Checks the terrain adjustments a dimension applies to imported structures: for every registered jigsaw a
 * terrain-preparing adjustment applies to, the last matching adjustment must keep it within reference range.
 */
final class ImportedStructureEnvelopeRules {
    private static final Set<String> TERRAIN_ENVELOPE_MODES = Set.of(
            "BORE", "FORCE_CARVE", "VACUUM", "FLATTEN", "ENCASE");

    private final StructureRegistrySnapshot registries;
    private final NativeStructureSourceRules sourceRules;

    ImportedStructureEnvelopeRules(StructureRegistrySnapshot registries, NativeStructureSourceRules sourceRules) {
        this.registries = registries;
        this.sourceRules = sourceRules;
    }

    void validate(String dimensionKey, JSONObject dimension) {
        JSONObject policy = dimension.optJSONObject("importedStructures");
        JSONArray adjustments = policy == null ? null : policy.optJSONArray("adjustments");
        if (adjustments == null) {
            return;
        }
        List<String> orderedStructureKeys = new ArrayList<>(registries.structures());
        orderedStructureKeys.sort(String::compareTo);
        Map<String, EffectiveTerrainAdjustment> effective = effectiveAdjustments(
                dimensionKey, adjustments, orderedStructureKeys);
        for (String structureKey : orderedStructureKeys) {
            EffectiveTerrainAdjustment adjustment = effective.get(structureKey);
            if (adjustment == null || !preparesTerrain(adjustment)) {
                continue;
            }
            if (registries.jigsaws().contains(structureKey)) {
                sourceRules.validateRegisteredJigsawEnvelope(
                        adjustment.path() + " matched registered structure '" + structureKey + "'", structureKey);
            }
        }
    }

    /** The adjustment that wins for each registered structure: the last one with terrain that matches it. */
    private static Map<String, EffectiveTerrainAdjustment> effectiveAdjustments(
            String dimensionKey, JSONArray adjustments, List<String> orderedStructureKeys) {
        Map<String, EffectiveTerrainAdjustment> effective = new HashMap<>();
        for (int adjustmentIndex = 0; adjustmentIndex < adjustments.length(); adjustmentIndex++) {
            JSONObject adjustment = adjustments.optJSONObject(adjustmentIndex);
            if (adjustment == null || adjustment.optJSONObject("terrain") == null) {
                continue;
            }
            JSONArray matches = adjustment.optJSONArray("match");
            if (matches == null || matches.length() == 0) {
                continue;
            }
            String path = "Dimension '" + dimensionKey
                    + "' importedStructures.adjustments[" + adjustmentIndex + "]";
            for (String structureKey : orderedStructureKeys) {
                if (matchesStructure(matches, structureKey)) {
                    effective.put(structureKey, new EffectiveTerrainAdjustment(path, adjustment));
                }
            }
        }
        return effective;
    }

    private static boolean preparesTerrain(EffectiveTerrainAdjustment adjustment) {
        JSONObject terrain = adjustment.adjustment().optJSONObject("terrain");
        return terrain != null && TERRAIN_ENVELOPE_MODES.contains(
                terrain.optString("mode", "SOURCE").toUpperCase(Locale.ROOT));
    }

    private static boolean matchesStructure(JSONArray matches, String structureKey) {
        for (int matchIndex = 0; matchIndex < matches.length(); matchIndex++) {
            Object rawPattern = matches.opt(matchIndex);
            if (rawPattern instanceof String pattern
                    && matchesStructurePattern(pattern, structureKey)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesStructurePattern(String pattern, String structureKey) {
        String normalizedPattern = pattern == null ? "" : pattern.trim().toLowerCase(Locale.ROOT);
        String normalizedKey = structureKey == null ? "" : structureKey.trim().toLowerCase(Locale.ROOT);
        if (normalizedPattern.isEmpty() || !normalizedKey.startsWith(normalizedPattern)) {
            return false;
        }
        if (normalizedKey.length() == normalizedPattern.length()) {
            return true;
        }
        char patternEnd = normalizedPattern.charAt(normalizedPattern.length() - 1);
        if (patternEnd == ':' || patternEnd == '/' || patternEnd == '_') {
            return true;
        }
        char boundary = normalizedKey.charAt(normalizedPattern.length());
        return boundary == '/' || boundary == '_';
    }

    private record EffectiveTerrainAdjustment(String path, JSONObject adjustment) {
    }
}
