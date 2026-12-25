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
package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.documentation.Description;

@Description("The side of an object a door leads out of, with the object's front on the south side.")
public enum DoorSide {
    @Description("The back.")
    NORTH(BlockFace.NORTH),
    @Description("To the right for someone who looks at the front.")
    EAST(BlockFace.EAST),
    @Description("The front.")
    SOUTH(BlockFace.SOUTH),
    @Description("To the left for someone who looks at the front.")
    WEST(BlockFace.WEST),
    @Description("The top. The opening lies flat, and another piece stands on it.")
    UP(BlockFace.UP),
    @Description("The bottom. The opening lies flat, and another piece hangs under it.")
    DOWN(BlockFace.DOWN);

    private final BlockFace face;

    DoorSide(BlockFace face) {
        this.face = face;
    }

    public BlockFace face() {
        return face;
    }
}
