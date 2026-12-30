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
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("layout-piece")
@Accessors(chain = true)
@NoArgsConstructor
@Description("Objects a layout may place, and how often.")
@Data
public class IrisLayoutPiece {
    @ArrayType(type = IrisLayoutField.class)
    @Description("District overrides for a fitted building in a town or compound. Combine with Zone to give different areas their own numbers.")
    private KList<IrisLayoutField> district = new KList<>();

    @Required
    @ArrayType(type = String.class, min = 1)
    @RegistryListResource(IrisObject.class)
    @Description("The procedural objects or saved objects to choose from. Their front faces south.")
    private KList<String> place = new KList<>();

    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often this entry is chosen compared to the others.")
    private int weight = 1;

    @MinNumber(PackLimits.MIN_LAYOUT_SINK)
    @MaxNumber(PackLimits.MAX_LAYOUT_SINK)
    @Description("How many of its lowest layers go into the ground. Saved houses often keep their floor in the lowest layer, which needs 1.")
    private int sink = 0;

    @Description("Whether each of its columns goes up and down with the ground, like a road over a hill, instead of the ground being levelled for it. The sink layers go into the ground in every column. Good for pens and sheds, not for houses. Only the buildings of a town and the pieces of an assembly can do so, and none with a door in its top or bottom.")
    private boolean followGround = false;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_LAYOUT_COPIES)
    @Description("How many the site has at least, if they fit. An assembly is not placed without them.")
    private int min = 0;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_LAYOUT_COPIES)
    @Description("How many the site has at most. 0 sets no limit.")
    private int max = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @ArrayType(type = Double.class, min = 2)
    @Description("Where in the site it may stand, as [from, to] from the middle (0) to the edge (1). In a dungeon it runs from the entrance (0) to the end room (1), in an assembly from the start (0) to the last piece (1).")
    private KList<Double> zone = new KList<Double>().qadd(0D).qadd(1D);

    /** Whether it may stand that far out, from the middle (0) to the edge (1). */
    boolean mayStand(double fromMiddle) {
        return PieceDraw.isInZone(zone, fromMiddle);
    }
}
