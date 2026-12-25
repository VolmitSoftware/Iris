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


package art.arcane.iris.studio.map;



// Tints multiply the block textures.
final class MinecraftBiomeColors {
    private static final BiomeTintColors DEFAULT = new BiomeTintColors(
            0x91BD59, BiomeTintColors.GrassColorModifier.NONE, 0x77AB2F, 0x5C3C32, 0x3F76E4);

    BiomeTintColors vanilla(String biome) {
        return switch (biome) {
            case "swamp", "minecraft:swamp", "mangrove_swamp", "minecraft:mangrove_swamp" -> new BiomeTintColors(DEFAULT.grass(),
                    BiomeTintColors.GrassColorModifier.SWAMP, 0x6A7039, DEFAULT.dryFoliage(), 0x617B64);
            case "dark_forest", "minecraft:dark_forest" -> new BiomeTintColors(DEFAULT.grass(), BiomeTintColors.GrassColorModifier.DARK_FOREST,
                    DEFAULT.foliage(), DEFAULT.dryFoliage(), DEFAULT.water());
            default -> DEFAULT;
        };
    }
}
