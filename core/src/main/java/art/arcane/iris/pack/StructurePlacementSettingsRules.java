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

import art.arcane.volmlib.util.json.JSONObject;

import java.util.List;
import java.util.Set;

/** Checks the grid, height band, ring and stilt settings of one structure placement. */
final class StructurePlacementSettingsRules {
    static final int DEFAULT_SPACING_CHUNKS = 32;
    static final int DEFAULT_SEPARATION_CHUNKS = 8;
    static final int DEFAULT_MIN_HEIGHT = -2032;
    static final int DEFAULT_MAX_HEIGHT = 2032;
    static final int DEFAULT_RING_COUNT = 128;
    static final int DEFAULT_RING_DISTANCE_CHUNKS = 32;
    static final int DEFAULT_RING_SPREAD = 3;

    private StructurePlacementSettingsRules() {
    }

    static void validate(String path, JSONObject placement, List<String> blockingErrors) {
        PackJsonFieldChecks.validateOptionalEnum(path, placement, "distribution",
                Set.of("RANDOM_SPREAD", "DENSITY", "CONCENTRIC_RINGS"), blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, placement, "spacing", 1, 4096, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "separation", 0, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "salt", Integer.MIN_VALUE, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path, placement, "density", 0D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "ringCount", 1, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "ringDistance", 1, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "ringSpread", 1, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "minHeight", Integer.MIN_VALUE, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, placement, "maxHeight", Integer.MIN_VALUE, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalBoolean(path, placement, "underground", blockingErrors);
        PackJsonFieldChecks.validateOptionalBoolean(path, placement, "underwater", blockingErrors);
        PackJsonFieldChecks.validateOptionalBoolean(path, placement, "allowWater", blockingErrors);
        PackJsonFieldChecks.validateOptionalEnum(path, placement, "nativeSuppression",
                Set.of("NONE", "REPLACE_SOURCE"), blockingErrors);
        validateRelations(path, placement, blockingErrors);
        validatePlacementId(path, placement, blockingErrors);
        validateStilt(path, placement, blockingErrors);
        StructureTerrainRules.validateNativeTerrain(path, placement, blockingErrors);
    }

    /** The integer a field holds, its default when absent, or null when it is not an exact integer. */
    static Integer integerValue(JSONObject object, String field, int defaultValue) {
        if (!object.has(field)) {
            return defaultValue;
        }
        Object rawValue = object.opt(field);
        if (!(rawValue instanceof Number number)) {
            return null;
        }
        double doubleValue = number.doubleValue();
        if (!Double.isFinite(doubleValue) || Math.rint(doubleValue) != doubleValue
                || doubleValue < Integer.MIN_VALUE || doubleValue > Integer.MAX_VALUE) {
            return null;
        }
        return number.intValue();
    }

    private static void validateRelations(String path, JSONObject placement, List<String> blockingErrors) {
        Integer spacing = integerValue(placement, "spacing", DEFAULT_SPACING_CHUNKS);
        Integer separation = integerValue(placement, "separation", DEFAULT_SEPARATION_CHUNKS);
        if (spacing != null && separation != null && separation >= spacing) {
            blockingErrors.add(path + ".separation must be smaller than spacing.");
        }
        Integer minimumHeight = integerValue(placement, "minHeight", DEFAULT_MIN_HEIGHT);
        Integer maximumHeight = integerValue(placement, "maxHeight", DEFAULT_MAX_HEIGHT);
        if (minimumHeight != null && maximumHeight != null && minimumHeight > maximumHeight) {
            blockingErrors.add(path + " has an inverted height band: minHeight must not exceed maxHeight.");
        }
        Integer ringCount = integerValue(placement, "ringCount", DEFAULT_RING_COUNT);
        Integer ringDistance = integerValue(placement, "ringDistance", DEFAULT_RING_DISTANCE_CHUNKS);
        Integer ringSpread = integerValue(placement, "ringSpread", DEFAULT_RING_SPREAD);
        if (ringCount == null || ringDistance == null || ringSpread == null
                || ringCount <= 0 || ringDistance <= 0 || ringSpread <= 0) {
            return;
        }
        long ringRadius = (long) Math.ceilDiv(ringCount, ringSpread) * ringDistance;
        if (ringRadius > Integer.MAX_VALUE) {
            blockingErrors.add(path + " concentric ring radius exceeds the supported chunk coordinate range.");
        }
    }

    private static void validatePlacementId(String path, JSONObject placement, List<String> blockingErrors) {
        if (!placement.has("placementId")) {
            return;
        }
        Object rawPlacementId = placement.opt("placementId");
        if (!(rawPlacementId instanceof String placementId)) {
            blockingErrors.add(path + ".placementId must be a string.");
        } else if (!placementId.isEmpty() && placementId.isBlank()) {
            blockingErrors.add(path + ".placementId must be omitted or non-blank.");
        } else if (!placementId.equals(placementId.trim())) {
            blockingErrors.add(path + ".placementId must not contain leading or trailing whitespace.");
        }
    }

    private static void validateStilt(String path, JSONObject placement, List<String> blockingErrors) {
        if (!placement.has("stilt") || placement.opt("stilt") == JSONObject.NULL) {
            return;
        }
        JSONObject stilt = placement.optJSONObject("stilt");
        if (stilt == null) {
            blockingErrors.add(path + ".stilt must be an object.");
            return;
        }
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path + ".stilt", stilt, "maxDepth", 1, 4064, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path + ".stilt", stilt, "spacing", 1, 64, blockingErrors);
        PackJsonFieldChecks.validateOptionalBoolean(
                path + ".stilt", stilt, "supportNonOccluding", blockingErrors);
        if (stilt.has("palette") && stilt.opt("palette") != JSONObject.NULL
                && stilt.optJSONObject("palette") == null) {
            blockingErrors.add(path + ".stilt.palette must be an object.");
        }
    }
}
