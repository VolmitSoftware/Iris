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

package art.arcane.iris.modded;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;

import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Guards the host structure-biome set Minecraft froze at startup against a hotload that would change it. */
public final class StructureBiomeUniverse {
    private StructureBiomeUniverse() {
    }

    public static void requireCompatible(
            IrisDimension active,
            IrisDimension replacement
    ) {
        IrisData activeData = Objects.requireNonNull(active.getLoader(),
                "Active Iris dimension has no pack loader");
        IrisData replacementData = Objects.requireNonNull(replacement.getLoader(),
                "Replacement Iris dimension has no pack loader");
        requireCompatible(
                ModdedBiomeKeySets.collectStructureBiomeKeys(active, activeData),
                ModdedBiomeKeySets.collectStructureBiomeKeys(replacement, replacementData));
    }

    static void requireCompatible(Set<String> active, Set<String> replacement) {
        if (active.equals(replacement)) {
            return;
        }
        throw new IllegalArgumentException("Iris cannot hotload a changed host structure-biome derivative set "
                + "from " + new TreeSet<>(active) + " to " + new TreeSet<>(replacement)
                + ". Restart the server so Minecraft can rebuild its immutable structure state.");
    }
}
