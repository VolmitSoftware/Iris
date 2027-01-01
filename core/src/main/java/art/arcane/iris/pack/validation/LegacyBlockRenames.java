/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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
package art.arcane.iris.pack.validation;

import java.util.Map;

/** The blocks that Minecraft renamed within the versions Iris runs on, or shortly before, with the name to try instead. */
public final class LegacyBlockRenames {
    private static final Map<String, String> NAMES = Map.of(
            "minecraft:grass", "minecraft:short_grass",
            "minecraft:short_grass", "minecraft:grass",
            "minecraft:chain", "minecraft:iron_chain",
            "minecraft:iron_chain", "minecraft:chain");

    private LegacyBlockRenames() {
    }

    public static Map<String, String> names() {
        return NAMES;
    }

    /** The other name of a normalized state with its properties, or null when it has none. */
    public static String renamed(String normalizedState) {
        String name = NAMES.get(ContentGate.baseKey(normalizedState));
        return name == null ? null : name + normalizedState.substring(ContentGate.baseKey(normalizedState).length());
    }
}
