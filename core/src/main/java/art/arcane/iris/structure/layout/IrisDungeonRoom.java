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

import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("dungeon-room")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A kind of room a dungeon builds itself, out of the theme's materials.")
@Data
public class IrisDungeonRoom {
    @Description("Its floor plan.")
    private DungeonRoomShape shape = DungeonRoomShape.RECTANGLE;

    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often it is chosen compared to the other rooms.")
    private int weight = 1;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOMS)
    @Description("How many the dungeon has at least, if they fit.")
    private int min = 0;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOMS)
    @Description("How many the dungeon has at most. 0 sets no limit.")
    private int max = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @ArrayType(type = Double.class, min = 2)
    @Description("Where in the dungeon it may be, as [from, to] from the entrance (0) to the end room (1).")
    private KList<Double> zone = new KList<Double>().qadd(0D).qadd(1D);

    @MinNumber(PackLimits.MIN_DUNGEON_ROOM_SIZE)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOM_SIZE)
    @Description("How wide it is between its walls, in blocks. Doors sit in the middle of a wall, so a size may come out one block larger.")
    private ProceduralValue width = ProceduralValue.range(7, 11);

    @MinNumber(PackLimits.MIN_DUNGEON_ROOM_SIZE)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOM_SIZE)
    @Description("How long it is from the way in to the far wall, in blocks.")
    private ProceduralValue length = ProceduralValue.range(7, 13);

    @MinNumber(PackLimits.MIN_DUNGEON_ROOM_HEIGHT)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOM_HEIGHT)
    @Description("How high it is from the floor to the ceiling, in blocks.")
    private ProceduralValue height = ProceduralValue.range(4, 6);

    @Description("How its ceiling is built. Unset takes one that suits the room. A curved one is as high as the room in the middle and lower at the walls.")
    @Unset(UnsetValue.FITTED)
    private DungeonCeiling ceiling = null;

    @MinNumber(PackLimits.MIN_DUNGEON_PILLARS)
    @MaxNumber(PackLimits.MAX_DUNGEON_PILLARS)
    @Description("How many blocks are free between two pillars, in a grid over the whole room. 0 builds no pillars. Unset gives a hall its two rows and a large room four.")
    @Unset(UnsetValue.FITTED)
    private Integer pillars = null;

    @MinNumber(PackLimits.MIN_DUNGEON_DAIS)
    @MaxNumber(PackLimits.MAX_DUNGEON_DAIS)
    @Description("How many steps the far end is raised by, for an altar or a throne. No corridor leads out of a raised end. Unset raises the end room by one step where it is long enough.")
    private Integer dais = null;

    @Description("Sinks the middle of the room for a pool or a pit. Unset leaves it level. A LABYRINTH has none.")
    private IrisDungeonBasin basin = null;

    @Description("If true a walk with a railing runs along its walls halfway up, with stairs or a ladder to it. It needs a height of 8, more where the doors are higher than 3, and leaves a raised end open. A CAVERN and a LABYRINTH have none.")
    private boolean gallery = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that it is walled up, from 0 to 1, and only a patch of rubble at the end of a corridor shows where to dig. That is never the end room or one that leads on to others, so with 1 it only stands where the dungeon branches.")
    private double secret = 0;

    @Description("If true it is hewn out of the rock: its walls are uneven and bare, and timber holds the ceiling.")
    private boolean rough = false;

    @ArrayType(type = RoomFurniture.class)
    @Description("What stands in it, the same as in the rooms of a building.")
    private KList<RoomFurniture> furniture = new KList<>();
}
