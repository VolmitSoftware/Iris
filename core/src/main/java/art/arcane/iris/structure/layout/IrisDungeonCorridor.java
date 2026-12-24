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
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("dungeon-corridor")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A kind of corridor between the rooms of a dungeon.")
@Data
public class IrisDungeonCorridor {
    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often it is chosen compared to the other corridors.")
    private int weight = 1;

    @Description("How they are built.")
    private DungeonCorridorStyle style = DungeonCorridorStyle.VAULT;

    @MinNumber(PackLimits.MIN_DUNGEON_CORRIDOR_WIDTH)
    @MaxNumber(PackLimits.MAX_DUNGEON_CORRIDOR_WIDTH)
    @Description("How wide they are between their walls, in blocks. A CANAL is at least 3 wide.")
    private ProceduralValue width = ProceduralValue.constant(3);

    @MinNumber(PackLimits.MIN_DUNGEON_CORRIDOR_HEIGHT)
    @MaxNumber(PackLimits.MAX_DUNGEON_CORRIDOR_HEIGHT)
    @Description("How high they are, in blocks.")
    private ProceduralValue height = ProceduralValue.constant(4);

    @MinNumber(PackLimits.MIN_DUNGEON_SUPPORTS)
    @MaxNumber(PackLimits.MAX_DUNGEON_SUPPORTS)
    @Description("How many blocks apart the ribs of a VAULT or the timber frames of a TUNNEL stand. 0 builds none.")
    private int supports = 5;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the openings to rooms have a door, from 0 (all are open arches) to 1 (all).")
    private double doors = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the corridors have rails laid, from 0 (none) to 1 (all). Corridors that stray have none.")
    private double rails = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far they stray from the straight way, from 0 (not at all) to 1 (up to 5 blocks). A CANAL and a CHASM run straight.")
    private double wander = 0;

    @RegistryListBlockType
    @Description("The fluid in a CANAL, or at the bottom of a CHASM. Unset takes water for a CANAL and leaves a CHASM dry.")
    @Unset(value = UnsetValue.SETTING, setting = "style")
    private String fluid = null;
}
