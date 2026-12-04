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

/** Checks the terrain preparation a structure placement asks for. */
final class StructureTerrainRules {
    private static final Set<String> NATIVE_ONLY_MODES = Set.of("VACUUM", "FLATTEN", "ENCASE");

    private StructureTerrainRules() {
    }

    static void validateNativeTerrain(String path, JSONObject placement,
                                      List<String> blockingErrors) {
        JSONObject terrain = placement.optJSONObject("terrain");
        if (placement.has("terrain") && placement.opt("terrain") != JSONObject.NULL && terrain == null) {
            blockingErrors.add(path + ".terrain must be an object.");
            return;
        }
        if (terrain == null) {
            return;
        }
        PackJsonFieldChecks.validateOptionalEnum(path + ".terrain", terrain, "mode",
                Set.of("SOURCE", "PRESERVE", "BORE", "FORCE_CARVE", "VACUUM", "FLATTEN", "ENCASE"), blockingErrors);
        PackJsonFieldChecks.validateOptionalEnum(path + ".terrain", terrain, "shape",
                Set.of("BOX", "ROUNDED", "ERODED"), blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path + ".terrain", terrain,
                "horizontalPadding", 0, 128, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path + ".terrain", terrain,
                "flattenRange", 0, 128, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path + ".terrain", terrain,
                "ceilingPadding", 0, 128, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path + ".terrain", terrain,
                "floorPadding", 0, 64, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path + ".terrain", terrain,
                "erosionStrength", 0D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path + ".terrain", terrain,
                "erosionFrequency", 0.001D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path + ".terrain", terrain,
                "lobeFrequency", 0D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path + ".terrain", terrain,
                "lobeStrength", 0D, 1D, blockingErrors);
        if (terrain.has("encasePalette") && terrain.opt("encasePalette") != JSONObject.NULL
                && terrain.optJSONObject("encasePalette") == null) {
            blockingErrors.add(path + ".terrain.encasePalette must be an object.");
        }
    }

    /** Editable Iris structures prepare their own footprint, so they cannot use the native-only modes. */
    static void validateEditableStructureTerrain(String path, JSONObject placement, List<String> blockingErrors) {
        JSONObject terrain = placement.optJSONObject("terrain");
        if (terrain == null) {
            return;
        }
        String mode = terrain.optString("mode", "SOURCE");
        if (NATIVE_ONLY_MODES.contains(mode)) {
            blockingErrors.add(path + ".terrain.mode " + mode
                    + " cannot target editable Iris structures; use nativeStructures or "
                    + "importedStructures.adjustments for native terrain preparation.");
        }
    }
}
