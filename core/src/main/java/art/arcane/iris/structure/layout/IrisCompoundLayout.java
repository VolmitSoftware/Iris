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
@Description("Buildings around a courtyard inside a wall with towers and a gate: castles, monasteries and forts. It is as large as its buildings need.")
@Data
public class IrisCompoundLayout implements LayoutPlanner {
    @Description("The ground plan of the wall.")
    private CompoundOutline outline = CompoundOutline.RECTANGLE;

    @Description("The wall around it.")
    private IrisLayoutWall wall = new IrisLayoutWall();

    @Required
    @ArrayType(type = IrisLayoutPiece.class, min = 1)
    @Description("One of these is the main building: the keep of a castle, the church of a monastery, the hall of a fort. It is placed first.")
    private KList<IrisLayoutPiece> main = new KList<>();

    @Description("Where the main building stands. With a cloister it stands beside that.")
    private MainPlace mainPlace = MainPlace.OPPOSITE_GATE;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("The other buildings. They stand in rows along the wall and face the courtyard. One whose zone ends below 1 stands further into the yard.")
    private KList<IrisLayoutPiece> buildings = new KList<>();

    @MinNumber(PackLimits.MIN_COMPOUND_BUILDINGS)
    @MaxNumber(PackLimits.MAX_COMPOUND_BUILDINGS)
    @Description("How many other buildings it has. It has more where the least numbers of the entries add up to more.")
    private ProceduralValue count = ProceduralValue.constant(6);

    @MinNumber(PackLimits.MIN_COMPOUND_SPACING)
    @MaxNumber(PackLimits.MAX_COMPOUND_SPACING)
    @Description("How many free blocks are kept between buildings.")
    private int spacing = 1;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("One of these stands in the middle of the courtyard, like a well or a tree. Empty leaves it open.")
    private KList<IrisLayoutPiece> center = new KList<>();

    @Description("A garden with a covered walk that the buildings gather around. Unset sets them along the wall.")
    private IrisCompoundCloister cloister;

    @Description("A second wall around the main building, for large castles. Unset has none.")
    private IrisCompoundWard ward;

    @Description("What it does to the land inside the wall.")
    private SiteGround ground = SiteGround.SMOOTH;

    @MinNumber(PackLimits.MIN_COMPOUND_SLOPE)
    @MaxNumber(PackLimits.MAX_COMPOUND_SLOPE)
    @Description("How steep the land may be, in blocks up per block along. Where it is steeper, or a cliff cuts through it, the compound moves aside, or is not placed.")
    private double maxSlope = 0.5;

    @MinNumber(PackLimits.MIN_LAYOUT_CLEARANCE)
    @MaxNumber(PackLimits.MAX_LAYOUT_CLEARANCE)
    @Description("Trees that reach lower than this many blocks above the yard are cleared. Lower values leave ruins overgrown.")
    private int clearance = PackLimits.MAX_LAYOUT_CLEARANCE;

    @Description("Paves the courtyard. The paving thins out toward the wall, and more so where the site is decayed. Unset keeps the biome's surface.")
    private IrisMaterialPalette floor;

    @Description("What the paths from the gate to every door are made of, and the road outside the gate. Unset lays none.")
    private IrisMaterialPalette path;

    @MinNumber(PackLimits.MIN_SITE_PATH_WIDTH)
    @MaxNumber(PackLimits.MAX_SITE_PATH_WIDTH)
    @Description("How wide the paths are.")
    private int pathWidth = 3;

    @MinNumber(PackLimits.MIN_COMPOUND_ROAD)
    @MaxNumber(PackLimits.MAX_COMPOUND_ROAD)
    @Description("How far the road runs on outside the gate before it fades out, in blocks.")
    private int road = 24;

    @Override
    public LayoutPlan plan(LayoutContext context) {
        return new CompoundPlanner(this, context).plan();
    }

    @Override
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> pieces = new ArrayList<>(main);
        pieces.addAll(buildings);
        pieces.addAll(center);
        pieces.addAll(wall.pieces());
        if (ward != null) {
            pieces.addAll(ward.getBuildings());
            pieces.addAll(ward.getWall().pieces());
        }
        return pieces;
    }
}
