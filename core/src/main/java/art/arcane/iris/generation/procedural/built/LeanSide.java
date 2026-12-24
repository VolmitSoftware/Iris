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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.documentation.Description;

@Description("The side a building leans over to, with its front door on the south side.")
public enum LeanSide {
    @Description("To the right for someone who looks at the front door.")
    EAST(BlockFace.EAST),
    @Description("To the left for someone who looks at the front door.")
    WEST(BlockFace.WEST),
    @Description("Back, away from the front door.")
    NORTH(BlockFace.NORTH),
    @Description("Forward, over the front door.")
    SOUTH(BlockFace.SOUTH);

    private final BlockFace face;

    LeanSide(BlockFace face) {
        this.face = face;
    }

    BlockFace face() {
        return face;
    }
}
