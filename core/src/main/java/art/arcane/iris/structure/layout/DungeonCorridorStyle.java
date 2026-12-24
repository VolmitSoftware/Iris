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

@Description("How the corridors of a dungeon are built.")
public enum DungeonCorridorStyle {
    @Description("Paved and walled, with a vaulted ceiling and ribs.")
    VAULT,
    @Description("Dug through the rock with uneven walls, held up by timber. Only where a cave opens beside it is it closed with the theme's wall.")
    TUNNEL,
    @Description("Dug by an animal: round, soft and uneven, without ribs or timber, and lined with the theme's wall, floor and ceiling.")
    BURROW,
    @Description("Vaulted, with a channel of fluid down the middle, a walk to either side and small bridges. Stairs have no channel.")
    CANAL,
    @Description("Vaulted, but where there is room it comes out on a bridge over a deep cleft in the rock, with a ladder back up. The role rock gives the walls of the cleft, or it is bare.")
    CHASM
}
