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

import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("dungeon-content")
@Accessors(chain = true)
@NoArgsConstructor
@Description("Something the rooms or corridors of a dungeon hold: chests with loot, spawners, or whole objects such as tombs.")
@Data
public class IrisDungeonContent {
    @Description("Which parts of the dungeon it is put in.")
    private DungeonArea area = DungeonArea.ROOMS;

    @MinNumber(0)
    @MaxNumber(1)
    @ArrayType(type = Double.class, min = 2)
    @Description("Where in the dungeon it may be, as [from, to] from the entrance (0) to the end room (1).")
    private KList<Double> zone = new KList<Double>().qadd(0D).qadd(1D);

    @ArrayType(type = RoomFurniture.class)
    @Description("Pieces built from single blocks, the same as in the rooms of a building. A count written as a curve runs from the entrance to the end room, so [[0, 0], [1, 3]] puts more toward the end.")
    private KList<RoomFurniture> furniture = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Objects to choose from, only for rooms. Their front faces the room.")
    private KList<IrisLayoutPiece> objects = new KList<>();

    @Description("Where the objects stand: WALL, CORNER, FAR_WALL or MIDDLE.")
    private FurnitureSpot at = FurnitureSpot.WALL;

    @MinNumber(PackLimits.MIN_DUNGEON_CONTENT_COUNT)
    @MaxNumber(PackLimits.MAX_DUNGEON_CONTENT_COUNT)
    @Description("How many objects each room gets. A curve runs from the entrance to the end room, and 0.2 gives every fifth room one.")
    private ProceduralValue count = ProceduralValue.constant(1);
}
