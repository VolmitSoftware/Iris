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

@Description("How a dungeon is entered.")
public enum DungeonWay {
    @Description("Stairs down from the surface.")
    STAIRS,
    @Description("A shaft with a ladder down from the surface.")
    SHAFT,
    @Description("Nothing shows at the surface. The first room opens into a cave when one is near, and stays sealed otherwise.")
    NONE
}
