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

package art.arcane.iris.generation.block;

import java.util.Set;

/** The workstations and bells villagers claim. */
public final class VillagePoints {
    private static final Set<String> STATIONS = Set.of(
            "minecraft:barrel", "minecraft:bell", "minecraft:blast_furnace", "minecraft:brewing_stand",
            "minecraft:cartography_table", "minecraft:cauldron", "minecraft:composter", "minecraft:fletching_table",
            "minecraft:grindstone", "minecraft:lava_cauldron", "minecraft:lectern", "minecraft:loom",
            "minecraft:powder_snow_cauldron", "minecraft:smithing_table", "minecraft:smoker", "minecraft:stonecutter",
            "minecraft:water_cauldron");

    private VillagePoints() {
    }

    /** @param block a block as a pack writes it, with or without properties */
    public static boolean isStation(String block) {
        int bracket = block.indexOf('[');
        String material = bracket < 0 ? block : block.substring(0, bracket);
        return STATIONS.contains(material.indexOf(':') < 0 ? "minecraft:" + material : material);
    }
}
