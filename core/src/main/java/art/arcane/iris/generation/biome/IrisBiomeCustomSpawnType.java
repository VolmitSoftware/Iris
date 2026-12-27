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

package art.arcane.iris.generation.biome;

import art.arcane.volmlib.util.documentation.Description;

@Description("The mob spawn group")
public enum IrisBiomeCustomSpawnType {
    @Description("Typical monsters that spawn at night, like zombies and skeletons")
    MONSTER,

    @Description("Typical creatures like sheep, pigs, cows")
    CREATURE,

    @Description("Eg bats")
    AMBIENT,

    @Description("Axolotls")
    AXOLOTLS,

    @Description("Odd spawn group but ok")
    UNDERGROUND_WATER_CREATURE,

    @Description("Water mobs like squid, dolphins")
    WATER_CREATURE,

    @Description("Fish")
    WATER_AMBIENT,

    @Description("Unknown")
    MISC;

    /** The group the server names, since the game has moved some mobs between its versions; what the pack says when it names none. */
    public static IrisBiomeCustomSpawnType of(String category, IrisBiomeCustomSpawnType authored) {
        for (IrisBiomeCustomSpawnType type : values()) {
            if (type.name().equalsIgnoreCase(category)) {
                return type;
            }
        }
        return authored == null ? MISC : authored;
    }
}
