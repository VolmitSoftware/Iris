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
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Buildings along streets around a square, from a hamlet to a town with fields around it.")
@Data
public class IrisTownLayout implements LayoutPlanner {
    @Required
    @ArrayType(type = IrisLayoutPiece.class, min = 1)
    @Description("The buildings. Each faces a road. A procedural object with the params width and depth gets a plot of its own size within their ranges.")
    private KList<IrisLayoutPiece> buildings = new KList<>();

    @MinNumber(PackLimits.MIN_TOWN_BUILDINGS)
    @MaxNumber(PackLimits.MAX_TOWN_BUILDINGS)
    @Description("How many buildings the town has, if the land has room for them. It has more where the least numbers of the entries add up to more. About 5 make a hamlet and 35 a town.")
    private ProceduralValue count = ProceduralValue.range(12, 18);

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("One of these stands in the middle of the square: a well, a market cross, a statue. Empty leaves the square open.")
    private KList<IrisLayoutPiece> center = new KList<>();

    @MinNumber(PackLimits.MIN_TOWN_SQUARE)
    @MaxNumber(PackLimits.MAX_TOWN_SQUARE)
    @Description("How wide the square is, in blocks. It is always wide enough for what stands in its middle.")
    private ProceduralValue square = ProceduralValue.range(13, 19);

    @Description("What the square is paved with. Unset paves it like the main roads.")
    private IrisMaterialPalette squareSurface;

    @MinNumber(PackLimits.MIN_TOWN_ROADS)
    @MaxNumber(PackLimits.MAX_TOWN_ROADS)
    @Description("How many main roads leave the square. A road that would end in water or at a cliff is left out.")
    private ProceduralValue roads = ProceduralValue.range(3, 4);

    @Description("The main roads. They lead from the square out of the town and fade into a track.")
    private IrisTownRoad road = new IrisTownRoad();

    @Description("The lanes that branch off the main roads where there is room for more buildings, and the paths to the doors.")
    private IrisTownRoad lane = new IrisTownRoad().setWidth(3);

    @MinNumber(PackLimits.MIN_TOWN_SPACING)
    @MaxNumber(PackLimits.MAX_TOWN_SPACING)
    @Description("How many free blocks are kept between buildings, as a curve from the square (0) to the edge of the town (1).")
    private ProceduralValue spacing = ProceduralValue.constant(2);

    @MinNumber(PackLimits.MIN_TOWN_SETBACK)
    @MaxNumber(PackLimits.MAX_TOWN_SETBACK)
    @Description("How many blocks lie between a building and its road, as a curve from the square (0) to the edge of the town (1).")
    private ProceduralValue setback = ProceduralValue.constant(2);

    @ArrayType(type = IrisTownField.class)
    @Description("Fields, pens and orchards along the roads, laid out after the buildings.")
    private KList<IrisTownField> fields = new KList<>();

    @MinNumber(PackLimits.MIN_TOWN_FIELDS)
    @MaxNumber(PackLimits.MAX_TOWN_FIELDS)
    @Description("How many fields the town has, if the land has room for them.")
    private ProceduralValue fieldCount = ProceduralValue.range(4, 7);

    @ArrayType(type = IrisTownField.class)
    @Description("Gardens behind the buildings.")
    private KList<IrisTownField> gardens = new KList<>();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the buildings have a garden, from 0 (none) to 1 (all that have room).")
    private double gardenChance = 0.7;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("What stands along the roads and around the square: lamps, benches, carts, stalls.")
    private KList<IrisLayoutPiece> furniture = new KList<>();

    @MinNumber(PackLimits.MIN_TOWN_FURNITURE_SPACING)
    @MaxNumber(PackLimits.MAX_TOWN_FURNITURE_SPACING)
    @Description("How many blocks along the road lie between two pieces of furniture, as a curve from the square (0) to the edge of the town (1).")
    private ProceduralValue furnitureSpacing = ProceduralValue.constant(10);

    @Description("A wall around the town. The main roads leave through its gates, and the fields lie outside. Where a river runs through the town the wall ends in a tower at each bank. A walled town needs two or three more chunks than an open one. Unset builds none.")
    private IrisLayoutWall wall;

    @MinNumber(PackLimits.MIN_LAYOUT_CLEARANCE)
    @MaxNumber(PackLimits.MAX_LAYOUT_CLEARANCE)
    @Description("Trees that reach lower than this many blocks above the town are cleared. Lower values leave ruins overgrown.")
    private int clearance = PackLimits.MAX_LAYOUT_CLEARANCE;

    @Description("What holds steps of two blocks and more where there is no room for a slope, like beside a road. Everywhere else the ground slopes into the land. Unset leaves such steps bare.")
    private IrisMaterialPalette retaining;

    @Override
    public LayoutPlan plan(LayoutContext context) {
        return new TownPlanner(this, context).plan();
    }

    @Override
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> pieces = new ArrayList<>(buildings);
        pieces.addAll(center);
        pieces.addAll(furniture);
        fields.forEach(field -> pieces.addAll(field.getObjects()));
        gardens.forEach(garden -> pieces.addAll(garden.getObjects()));
        if (wall != null) {
            pieces.addAll(wall.pieces());
        }
        return pieces;
    }
}
