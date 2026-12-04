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

package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;

import java.util.Locale;

/**
 * Matches the structure keys a locate request names against placements. A key names an Iris structure by its
 * placement reference, its load key or its {@code vanillaSource}, or a native structure by its registry key.
 */
final class StructureKeys {
    private StructureKeys() {
    }

    static String normalize(String key) {
        return key == null ? "" : key.toLowerCase(Locale.ROOT);
    }

    static boolean matches(IrisStructurePlacement placement, String key, IrisData data) {
        if (placement == null || key == null || data == null) {
            return false;
        }
        String normalizedKey = normalize(key);
        return namesNativeStructure(placement, normalizedKey) || namesIrisStructure(placement, normalizedKey, data);
    }

    static boolean matchesResolved(IrisStructureLocator.ResolvedPlacement resolved, String key) {
        return names(resolved.structureKey(), resolved.structure(), normalize(key));
    }

    private static boolean namesNativeStructure(IrisStructurePlacement placement, String normalizedKey) {
        if (placement.getNativeStructures() == null) {
            return false;
        }
        for (IrisNativeStructure source : placement.getNativeStructures()) {
            if (source != null && normalize(source.getStructure()).equals(normalizedKey)) {
                return true;
            }
        }
        return false;
    }

    private static boolean namesIrisStructure(IrisStructurePlacement placement, String normalizedKey, IrisData data) {
        if (placement.getStructures() == null) {
            return false;
        }
        for (String structureKey : placement.getStructures()) {
            if (structureKey == null || structureKey.isBlank()) {
                continue;
            }
            IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
            if (structure != null && names(structureKey, structure, normalizedKey)) {
                return true;
            }
        }
        return false;
    }

    private static boolean names(String structureKey, IrisStructure structure, String normalizedKey) {
        return normalize(structureKey).equals(normalizedKey)
                || normalize(structure.getLoadKey()).equals(normalizedKey)
                || normalize(structure.getVanillaSource()).equals(normalizedKey);
    }
}
