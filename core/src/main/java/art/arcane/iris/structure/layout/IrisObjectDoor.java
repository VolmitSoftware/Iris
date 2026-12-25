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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("object-door")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A doorway of a saved object.")
@Data
public class IrisObjectDoor {
    @Required
    @Description("The side of the object it leads out of.")
    private DoorSide side = DoorSide.SOUTH;

    @Required
    @Description("The lowest block of the doorway, at its western end, or its northern end on the east and west sides. Counted from the object's lowest north-western corner, which is 0, 0, 0.")
    private IrisPosition position = new IrisPosition();

    @MinNumber(PackLimits.MIN_DOOR_SIZE)
    @MaxNumber(PackLimits.MAX_DOOR_SIZE)
    @Description("How many blocks wide the doorway is.")
    private int width = 1;

    @MinNumber(PackLimits.MIN_DOOR_SIZE)
    @MaxNumber(PackLimits.MAX_DOOR_SIZE)
    @Description("How many blocks high the doorway is.")
    private int height = 2;

    @FreeText
    @Description("Doors join when they are of the same kind and size, so another name keeps halls and sewers apart.")
    private String kind = "door";
}
