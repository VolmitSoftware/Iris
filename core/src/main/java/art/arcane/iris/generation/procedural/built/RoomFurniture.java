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

import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;

import java.util.List;

@Snippet("procedural-furniture")
@Description("A piece of furniture. It is left out where it would block a door, the stairs or the only way through a room.")
public final class RoomFurniture {
    @Description("Where in the room it goes.")
    private FurnitureSpot at = FurnitureSpot.WALL;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("How many the room gets, as far as there is space.")
    private ProceduralValue count = ProceduralValue.constant(1);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("How many stand side by side, such as a row of shelves.")
    private ProceduralValue row = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance the room has it.")
    private double chance = 1;

    @Description("What has to hold for the room to have it.")
    private ProceduralCondition when;

    @Required
    @Description("Its blocks.")
    @ArrayType(type = FurnitureBlock.class, min = 1)
    private List<FurnitureBlock> blocks = List.of();

    public FurnitureSpot at() {
        return at == null ? FurnitureSpot.WALL : at;
    }

    ProceduralValue count() {
        return count;
    }

    ProceduralValue row() {
        return row;
    }

    double chance() {
        return chance;
    }

    ProceduralCondition when() {
        return when;
    }

    List<FurnitureBlock> blocks() {
        return blocks == null ? List.of() : blocks;
    }
}
