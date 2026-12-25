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
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A doorway of a saved object.")
@Data
public class IrisObjectDoor {
    /** The kind that no door has: what leads to it alone leads nowhere. */
    public static final String NOWHERE = "none";

    @Required
    @Description("The side of the object it leads out of.")
    private DoorSide side = DoorSide.SOUTH;

    @Required
    @Description("The lowest block of the doorway, at its western end, or its northern end on the east and west sides. For UP and DOWN it is the north-western corner of the opening. Counted from the object's lowest north-western corner, which is 0, 0, 0.")
    private IrisPosition position = new IrisPosition();

    @MinNumber(PackLimits.MIN_DOOR_SIZE)
    @MaxNumber(PackLimits.MAX_DOOR_SIZE)
    @Description("How many blocks wide the doorway is. For UP and DOWN it is counted from west to east.")
    private int width = 1;

    @MinNumber(PackLimits.MIN_DOOR_SIZE)
    @MaxNumber(PackLimits.MAX_DOOR_SIZE)
    @Description("How many blocks high the doorway is. For UP and DOWN it is counted from north to south.")
    private int height = 2;

    @FreeText
    @Description("What the doorway is called. Another name keeps halls and sewers apart: a door only takes a new piece by a door of the same size whose kind is in its leadsTo.")
    private String kind = "door";

    @FreeText
    @ArrayType(type = String.class)
    @Description("The kinds of door a new piece may be joined by here. Empty takes the door's own kind, and none alone lets nothing go on. Only the door of the piece that already stands is asked, never the one of the new piece.")
    private KList<String> leadsTo = new KList<>();

    @Description("Whether a piece over an UP door or under a DOWN door may be turned any way its own door fits. Off keeps its front on the same side as the front of the piece it goes on from. Only the door of the piece that already stands is asked.")
    private boolean turns = true;

    @Description("Whether Iris opens the doorway where something goes on and fills it where nothing does. Off leaves its blocks as saved.")
    private boolean cuts = true;
}
