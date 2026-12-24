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

import art.arcane.volmlib.util.documentation.Description;

@Description("How the ceiling of a room is built.")
public enum DungeonCeiling {
    @Description("Level from wall to wall.")
    FLAT,
    @Description("A round vault from one side to the other, along the way one walks in. At the end of an APSE it closes in half a dome.")
    VAULT,
    @Description("A dome over the middle of the room.")
    DOME,
    @Description("Level, with timber beams across.")
    BEAMS,
    @Description("Uneven rock that hangs down in places.")
    ROCK
}
