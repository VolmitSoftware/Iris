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

/** The biomes that Minecraft added within the versions Iris runs on, with the one that grew in their place before. */
public final class LaterBiomes {
    private static final Map<String, String> OLDER = Map.of(
            "minecraft:pale_garden", "minecraft:dark_forest",
            "minecraft:sulfur_caves", "minecraft:dripstone_caves",
            "minecraft:dappled_forest", "minecraft:birch_forest",
            "minecraft:ice_caves", "minecraft:dripstone_caves");

    private LaterBiomes() {
    }

    /** The older biome for a normalized key, or null when the biome is not one of these. */
    public static String older(String key) {
        return OLDER.get(key);
    }
}
