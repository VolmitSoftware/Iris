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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("dungeon-basin")
@Accessors(chain = true)
@NoArgsConstructor
@Description("The sunken middle of a room of a dungeon: a pool with a fluid in it, or a pit without one.")
@Data
public class IrisDungeonBasin {
    @MinNumber(PackLimits.MIN_DUNGEON_BASIN_DEPTH)
    @MaxNumber(PackLimits.MAX_DUNGEON_BASIN_DEPTH)
    @Description("How deep it is, in blocks. A dry one has steps all around down to 3 blocks, and a railing and stairs or a ladder down from 4.")
    private ProceduralValue depth = ProceduralValue.constant(3);

    @MinNumber(PackLimits.MIN_DUNGEON_BASIN_EDGE)
    @MaxNumber(PackLimits.MAX_DUNGEON_BASIN_EDGE)
    @Description("How many blocks of floor stay free between it and the walls. In a RING it takes the place of the core instead.")
    private int edge = 2;

    @RegistryListBlockType
    @Description("The fluid that fills it up to the floor. Unset leaves it dry.")
    private String fluid = null;

    @Description("If true a bridge leads over it from every door, except over a dry one with steps all around.")
    private boolean bridge = true;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of it islands take that are level with the floor, from 0 (none) to 1 (about half of it). With a bridge, planks lead to them.")
    private double islands = 0;
}
