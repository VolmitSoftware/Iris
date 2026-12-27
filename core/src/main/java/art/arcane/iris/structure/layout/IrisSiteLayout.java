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
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Objects in a ring, a grid, along an axis or scattered: stone circles, graveyards, temple courts and camps.")
@Data
public class IrisSiteLayout implements LayoutPlanner {
    @Description("How the objects are arranged.")
    private SitePattern pattern = SitePattern.RING;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("The objects that are arranged. Empty leaves the center to stand alone.")
    private KList<IrisLayoutPiece> objects = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("One of these is what the others are arranged around: it stands in the middle, or at the far end of an AXIS or a GRID. Empty leaves the middle open.")
    private KList<IrisLayoutPiece> center = new KList<>();

    @MinNumber(PackLimits.MIN_SITE_OBJECTS)
    @MaxNumber(PackLimits.MAX_SITE_OBJECTS)
    @Description("How many objects are arranged. With several rings it is the number in the innermost one, and the outer ones take more.")
    private ProceduralValue count = ProceduralValue.constant(8);

    @MinNumber(PackLimits.MIN_SITE_RINGS)
    @MaxNumber(PackLimits.MAX_SITE_RINGS)
    @Description("How many rings a RING site has.")
    private int rings = 1;

    @MinNumber(PackLimits.MIN_SITE_RADIUS)
    @MaxNumber(PackLimits.MAX_SITE_RADIUS)
    @Description("The radius of the innermost ring, or how far SCATTER spreads, in blocks; it spreads farther when its largest object finds no room otherwise. Unset makes it as large as the objects need.")
    @Unset(UnsetValue.FITTED)
    private ProceduralValue radius;

    @MinNumber(PackLimits.MIN_SITE_SPACING)
    @MaxNumber(PackLimits.MAX_SITE_SPACING)
    @Description("How many free blocks are kept between objects.")
    private ProceduralValue spacing = ProceduralValue.constant(3);

    @Description("Which way the objects face. The center object always faces the entrance.")
    private SiteFacing facing = SiteFacing.CENTER;

    @MinNumber(PackLimits.MIN_SITE_STRAY)
    @MaxNumber(PackLimits.MAX_SITE_STRAY)
    @Description("How far an object may stand off its spot, in blocks.")
    private int stray = 0;

    @MinNumber(PackLimits.MIN_SITE_GAPS)
    @MaxNumber(PackLimits.MAX_SITE_GAPS)
    @Description("How many of the spots are left empty, from 0 (none) to 1 (all).")
    private double gaps = 0;

    @Description("What the site does to the land it stands on.")
    private SiteGround ground = SiteGround.FOLLOW;

    @MinNumber(PackLimits.MIN_SITE_SLOPE)
    @MaxNumber(PackLimits.MAX_SITE_SLOPE)
    @Description("How steep the land may be under a site that is not LEVEL, in blocks up per block along. With KEEP only the columns its objects stand in count. Where it is steeper the site moves aside, or is not placed.")
    private double maxSlope = 0.5;

    @MinNumber(PackLimits.MIN_SITE_CUT)
    @MaxNumber(PackLimits.MAX_SITE_CUT)
    @Description("How far a LEVEL site may dig into the land or stand over it, in blocks. Where it takes more the site moves aside, or is not placed.")
    private int maxCut = 5;

    @MinNumber(PackLimits.MIN_SITE_SHORE)
    @MaxNumber(PackLimits.MAX_SITE_SHORE)
    @Description("How many dry blocks a site without objects around its center keeps between that center and the water. Below 0 the sides of the center may reach that far into the water, as those of a stranded ship. Does nothing where the placement allows water.")
    private int shore = 13;

    @MinNumber(PackLimits.MIN_SITE_TERRACES)
    @MaxNumber(PackLimits.MAX_SITE_TERRACES)
    @Description("How many terraces a LEVEL site with the AXIS pattern may step down through toward its entrance.")
    private int terraces = 1;

    @MinNumber(PackLimits.MIN_LAYOUT_CLEARANCE)
    @MaxNumber(PackLimits.MAX_LAYOUT_CLEARANCE)
    @Description("Trees that reach lower than this many blocks above the site are cleared. 0 only clears them where objects stand, and so does ground KEEP.")
    private int clearance = 6;

    @Description("Paves the whole site. Unset keeps the biome's surface. The paving breaks up where the site is decayed.")
    private IrisMaterialPalette floor;

    @Description("What holds steps of two blocks and more where there is no room for a slope, like between two terraces. Everywhere else the ground slopes into the land. Unset leaves such steps bare.")
    private IrisMaterialPalette retaining;

    @Description("What the paths are made of: from the entrance to the middle, down the middle of a GRID, along the avenue of an AXIS and from every SCATTER object to the middle. Unset lays none.")
    private IrisMaterialPalette path;

    @Description("What the paths are made of where they climb. Stairs are turned up the slope. Unset keeps the path.")
    private IrisMaterialPalette steps;

    @MinNumber(PackLimits.MIN_SITE_PATH_WIDTH)
    @MaxNumber(PackLimits.MAX_SITE_PATH_WIDTH)
    @Description("How wide the paths and the avenue of an AXIS site are.")
    private int pathWidth = 3;

    @Description("Surrounds the site. Unset leaves it open.")
    private IrisLayoutFence fence;

    @Override
    public LayoutPlan plan(LayoutContext context) {
        return new SitePlanner(this, context).plan();
    }

    @Override
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> pieces = new ArrayList<>(center);
        pieces.addAll(objects);
        return pieces;
    }
}
