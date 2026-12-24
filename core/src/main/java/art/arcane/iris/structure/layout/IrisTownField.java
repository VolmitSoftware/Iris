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
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("town-field")
@Accessors(chain = true)
@NoArgsConstructor
@Description("A patch of ground that is worked: a field, a pen, an orchard or a garden. It is level where the land allows it and follows the slope elsewhere.")
@Data
public class IrisTownField {
    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often this entry is chosen compared to the others.")
    private int weight = 1;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_TOWN_FIELDS)
    @Description("How many the town has at most. 0 sets no limit.")
    private int max = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @ArrayType(type = Double.class, min = 2)
    @Description("Where in the town it may lie, as [from, to] from the square (0) to the edge (1).")
    private KList<Double> zone = new KList<Double>().qadd(0D).qadd(1D);

    @MinNumber(PackLimits.MIN_TOWN_FIELD_SIZE)
    @MaxNumber(PackLimits.MAX_TOWN_FIELD_SIZE)
    @Description("How wide it is along the road, in blocks. Uneven land gets the lowest width. A garden is as wide as its house instead.")
    private ProceduralValue width = ProceduralValue.range(9, 15);

    @MinNumber(PackLimits.MIN_TOWN_FIELD_SIZE)
    @MaxNumber(PackLimits.MAX_TOWN_FIELD_SIZE)
    @Description("How far it reaches away from the road or the house, in blocks. Uneven land gets the lowest depth.")
    private ProceduralValue depth = ProceduralValue.range(8, 13);

    @Description("What its ground is made of. Unset keeps the biome's surface.")
    private IrisMaterialPalette ground;

    @Description("What grows on it, one block high. Unset plants nothing.")
    private IrisMaterialPalette plants;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of it the plants cover, from 0 to 1.")
    private double planted = 1;

    @Description("What takes the place of every so many rows, like water between crops. Slopes have none. Unset leaves no furrows.")
    private IrisMaterialPalette furrow;

    @MinNumber(PackLimits.MIN_TOWN_FIELD_SPACING)
    @MaxNumber(PackLimits.MAX_TOWN_FIELD_SPACING)
    @Description("How many rows lie between two furrows.")
    private int furrowSpacing = 4;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Objects that stand on it in rows, like the trees of an orchard, a trough or a haystack.")
    private KList<IrisLayoutPiece> objects = new KList<>();

    @MinNumber(PackLimits.MIN_TOWN_FIELD_SPACING)
    @MaxNumber(PackLimits.MAX_TOWN_FIELD_SPACING)
    @Description("How many free blocks are kept between its objects.")
    private int objectSpacing = 2;

    @Description("Surrounds it. Its gate opens to the road, or beside the house. Unset leaves it open.")
    private IrisLayoutFence fence;
}
