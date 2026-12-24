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
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

@Description("A roof over the part it grows from, or over its own width and depth. It paints with the roles roof, trim for its edges and gable for the walls under its ends.")
public final class PartRoof implements BuiltPart {
    private static final BuildBox NO_PARENT = new BuildBox(0, 0, 0, 0, 0, 0);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from side to side. Unset, it covers its parent.")
    @Unset(UnsetValue.PARENT)
    private ProceduralValue width;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from front to back. Unset, it covers its parent.")
    @Unset(UnsetValue.PARENT)
    private ProceduralValue depth;

    @Description("The shape.")
    private RoofShape shape = RoofShape.GABLE;

    @Description("If true it covers a round plan, such as a round box. Only cones, domes and flat roofs can.")
    private boolean round = false;

    @Description("Which way the ridge of a gable, gambrel or shed roof runs.")
    private RoofRidge ridge = RoofRidge.LONG;

    @MinNumber(PackLimits.MIN_ROOF_PITCH)
    @MaxNumber(PackLimits.MAX_ROOF_PITCH)
    @Description("Blocks it rises for every block inward: 0.5 is shallow, 1 is one stair per block, 2 is steep.")
    private ProceduralValue pitch = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_OVERHANG)
    @Description("Blocks it reaches past the walls.")
    private ProceduralValue overhang = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from the edge over which it rises at half the pitch, so the eaves flare out.")
    private ProceduralValue flare = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_STOREY_HEIGHT)
    @Description("Blocks the parapet of a flat roof stands above the deck.")
    private ProceduralValue parapet = ProceduralValue.constant(1);

    @Description("If true the parapet of a flat roof has battlements.")
    private boolean battlements = false;

    @Description("What has to hold for a building to draw it among its roofs. A roof that is a part of its own has the part's \"when\" instead.")
    private ProceduralCondition when;

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildBox parent = site.parent() == null ? NO_PARENT : site.parent();
        BuildBox own = site.standing(Rolled.blocks(width, parent.width(), 1, PackLimits.MAX_BUILDING_SIZE, rng), 1, Rolled.blocks(depth, parent.depth(), 1, PackLimits.MAX_BUILDING_SIZE, rng));
        BuildBox walls = new BuildBox(width == null ? parent.minX() : own.minX(), 0, depth == null ? parent.minZ() : own.minZ(),
                width == null ? parent.maxX() : own.maxX(), 0, depth == null ? parent.maxZ() : own.maxZ());
        RoofStyle style = style(rng);
        // A flat roof lies level with the top of the walls under it.
        int firstY = site.parent() == null ? style.shape() == RoofShape.FLAT ? 1 : 0 : parent.maxY() + 1;
        if (round && style.shape() != RoofShape.DOME && style.shape() != RoofShape.FLAT) {
            style = style.shaped(RoofShape.CONE);
        }
        RoofDrawing roof = new RoofDrawing(new Mason(site), walls.grown(style.overhang()), style);
        RoofWing wing = new RoofWing(walls.minX(), walls.minZ(), walls.maxX(), walls.maxZ(), firstY, style.ridgeEastWest(walls.width(), walls.depth()),
                round ? PlanShape.ROUND : PlanShape.SQUARE, false, false, null);
        roof.add(wing);
        roof.draw((x, y, z) -> false);
        roof.closeGables((x, z) -> !round && walls.contains(x, 0, z) && (x == walls.minX() || x == walls.maxX() || z == walls.minZ() || z == walls.maxZ()), firstY, List.of());
        return new BuildBox(walls.minX() - style.overhang(), Math.min(roof.lowestY(), roof.highestY()), walls.minZ() - style.overhang(),
                walls.maxX() + style.overhang(), roof.highestY(), walls.maxZ() + style.overhang());
    }

    ProceduralCondition when() {
        return when;
    }

    RoofShape shape() {
        return shape == null ? RoofShape.GABLE : shape;
    }

    /** This roof with its ranges rolled. */
    RoofStyle style(RNG rng) {
        double rise = Rolled.number(pitch, 1, PackLimits.MIN_ROOF_PITCH, PackLimits.MAX_ROOF_PITCH, rng);
        int reach = Rolled.blocks(overhang, 1, 0, PackLimits.MAX_ROOF_OVERHANG, rng);
        int flared = Rolled.blocks(flare, 0, 0, PackLimits.MAX_BUILDING_SIZE, rng);
        int wall = Rolled.blocks(parapet, 1, 0, PackLimits.MAX_STOREY_HEIGHT, rng);
        return new RoofStyle(shape(), ridge == null ? RoofRidge.LONG : ridge, rise, reach, flared, wall, battlements);
    }

}
