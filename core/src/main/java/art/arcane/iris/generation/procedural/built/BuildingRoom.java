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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.documentation.Description;

import java.util.List;

@Snippet("procedural-room")
@Description("A kind of room, with what stands in it.")
public final class BuildingRoom {
    @FreeText
    @Description("What it is, such as kitchen or bedroom.")
    private String name = "";

    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often it is picked compared to the others that fit.")
    private int weight = 1;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_ROOMS)
    @Description("How many a building gets, in its larger rooms, before others are picked. Where there are too few rooms, one is cut off from a large one.")
    private int least = 0;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_ROOMS)
    @Description("The most a building has while another kind fits; 0 for no limit. Rooms left over take the kind with the highest most, then the highest weight.")
    private int most = 0;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_ROOM_SIZE)
    @Description("The smallest floor it fits on, in blocks.")
    private int smallest = 4;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOM_SIZE)
    @Description("The largest floor it fits on, in blocks; 0 for any.")
    private int largest = 0;

    @Description("The floors it may be on. Empty allows all of them.")
    @ArrayType(type = RoomLevel.class)
    private List<RoomLevel> levels = List.of();

    @Description("If true the front door may open into it.")
    private boolean entrance = true;

    @Description("If true it has a fireplace, with a chimney through the roof. A building has one.")
    private boolean hearth = false;

    @Description("What stands in it. Pieces named first are placed first.")
    @ArrayType(type = RoomFurniture.class)
    private List<RoomFurniture> furniture = List.of();

    @FreeText
    @Description("Prefer a room with an interior door to this named kind. Put required rooms first, for example kitchen before pantry.")
    private String beside = "";

    String beside() { return beside == null ? "" : beside; }

    String name() {
        return name == null ? "" : name;
    }

    int weight() {
        return Math.max(1, weight);
    }

    int least() {
        return least;
    }

    int most() {
        return most <= 0 ? Integer.MAX_VALUE : most;
    }

    boolean fits(int floorBlocks, RoomLevel level, boolean hasEntrance) {
        return floorBlocks >= smallest && (largest <= 0 || floorBlocks <= largest)
                && allowedOn(level) && (entrance || !hasEntrance);
    }

    boolean allowedOn(RoomLevel level) {
        return levels == null || levels.isEmpty() || levels.contains(level);
    }

    boolean hasSize() {
        return largest <= 0 || smallest <= largest;
    }

    boolean hearth() {
        return hearth;
    }

    List<RoomFurniture> furniture() {
        return furniture == null ? List.of() : furniture;
    }
}
