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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.documentation.Description;

@Description("Which open side a block needs for a material rule to apply to it.")
public enum RuleFace {
    @Description("Any side open to the air.")
    ANY,
    @Description("Open above.")
    UP,
    @Description("Open below.")
    DOWN,
    @Description("Open on a horizontal side.")
    SIDE;

    boolean covers(BlockFace face) {
        return switch (this) {
            case ANY -> true;
            case UP -> face == BlockFace.UP;
            case DOWN -> face == BlockFace.DOWN;
            case SIDE -> !face.isVertical();
        };
    }
}
