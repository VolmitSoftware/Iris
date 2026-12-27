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
import java.util.function.UnaryOperator;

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

    @Description("If true it covers a round plan, such as a round box. Every shape but GABLE, HIP, GAMBREL and SHED can.")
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

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_BEND)
    @Description("Blocks the tip of a witch hat, cone or onion hangs over to a side, or the ridge of a gable, hip, gambrel or mansard roof leans over.")
    private ProceduralValue bend = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_TILT)
    @Description("Blocks one end of the ridge of a gable, hip, gambrel or mansard roof is higher than the other.")
    private ProceduralValue tilt = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_BULGE)
    @Description("Blocks an onion or a mushroom swells past its edge.")
    private ProceduralValue bulge = ProceduralValue.constant(2);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_SWEEP)
    @Description("Blocks the corners of the eaves curl up on a gable, hip, gambrel, mansard or shed roof.")
    private ProceduralValue sweep = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_SAG)
    @Description("Blocks the middle of the ridge of a gable, hip or gambrel roof hangs below its ends.")
    private ProceduralValue sag = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of a mushroom is covered in spots of the role spot.")
    private ProceduralValue spots = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_FINIAL_HEIGHT)
    @Description("Blocks the posts on its tip, the ends of its ridge or the corners of its flat top are tall. They paint with the role finial. Unset, a dome or a steep roof ends in one block of the role trim.")
    @Unset(UnsetValue.FITTED)
    private ProceduralValue finial;

    @Description("If true a railing of the role finial runs along the ridge or around the flat top.")
    private boolean crest = false;

    @Description("If true a light of the role light hangs under every corner of the eaves of a gable, hip, gambrel, mansard or shed roof.")
    private boolean lanterns = false;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_RIBS)
    @Description("Stripes of the role spot that run from the edge of a dome, onion, cone or witch hat to its tip.")
    private ProceduralValue ribs = ProceduralValue.constant(0);

    @MinNumber(-PackLimits.MAX_ROOF_TWIST)
    @MaxNumber(PackLimits.MAX_ROOF_TWIST)
    @Description("Turns the stripes make on their way up. 0 runs them straight, 0.5 half around.")
    private ProceduralValue twist = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_ROOF_TURRETS)
    @Description("How many small turrets with pointed caps stand on the brim of a witch hat or cone. A roof less than about 7 blocks wide has no room for them.")
    private ProceduralValue turrets = ProceduralValue.constant(0);

    @Description("What has to hold for a building to draw it among its roofs. A roof that is a part of its own has the part's \"when\" instead.")
    private ProceduralCondition when;

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        return draw(site, round, UnaryOperator.identity(), rng);
    }

    /**
     * Draws it over a tower.
     *
     * @param round whether that is round
     * @param most  how many blocks it may reach past the walls
     */
    public BuildBox cover(BuildSite site, boolean round, int most, RNG rng) {
        return draw(site, round, style -> style.evenly().withOverhang(Math.min(style.overhang(), most)), rng);
    }

    private BuildBox draw(BuildSite site, boolean round, UnaryOperator<RoofStyle> fitting, RNG rng) {
        BuildBox parent = site.parent() == null ? NO_PARENT : site.parent();
        BuildBox own = site.standing(Rolled.blocks(width, parent.width(), 1, PackLimits.MAX_BUILDING_SIZE, rng), 1, Rolled.blocks(depth, parent.depth(), 1, PackLimits.MAX_BUILDING_SIZE, rng));
        BuildBox walls = new BuildBox(width == null ? parent.minX() : own.minX(), 0, depth == null ? parent.minZ() : own.minZ(),
                width == null ? parent.maxX() : own.maxX(), 0, depth == null ? parent.maxZ() : own.maxZ());
        RoofStyle style = fitting.apply(style(rng));
        // A flat roof lies level with the top of the walls under it.
        int firstY = site.parent() == null ? style.shape() == RoofShape.FLAT ? 1 : 0 : parent.maxY() + 1;
        if (round && style.shape() != RoofShape.DOME && style.shape() != RoofShape.FLAT && style.shape() != RoofShape.MANSARD && !style.shape().isRounded()) {
            style = style.shaped(RoofShape.CONE);
        }
        RoofDrawing roof = new RoofDrawing(new Mason(site), walls.grown(style.overhang()), style);
        RoofWing wing = new RoofWing(walls.minX(), walls.minZ(), walls.maxX(), walls.maxZ(), firstY, style.ridgeEastWest(walls.width(), walls.depth()),
                !round ? PlanShape.SQUARE : style.shape().isRounded() || style.even() || style.shape() == RoofShape.MANSARD ? PlanShape.DISC : PlanShape.ROUND, false, false, null);
        roof.add(wing);
        roof.draw((x, y, z) -> false);
        roof.closeGables((x, z) -> !round && walls.contains(x, 0, z) && (x == walls.minX() || x == walls.maxX() || z == walls.minZ() || z == walls.maxZ()), firstY, List.of());
        roof.raiseWalls(firstY);
        return new BuildBox(walls.minX() - style.overhang(), Math.min(roof.lowestY(), roof.highestY()), walls.minZ() - style.overhang(),
                walls.maxX() + style.overhang(), roof.highestY(), walls.maxZ() + style.overhang());
    }

    public ProceduralCondition when() {
        return when;
    }

    /** The most blocks it reaches past the walls. */
    public int reach() {
        int past = shape() == RoofShape.ONION ? 0 : most(overhang, PackLimits.MAX_ROOF_OVERHANG);
        return shape() == RoofShape.ONION || shape() == RoofShape.MUSHROOM ? past + most(bulge, PackLimits.MAX_ROOF_BULGE) : past;
    }

    private static int most(ProceduralValue value, int limit) {
        return value == null ? 0 : (int) Math.round(Math.min(value.highest(), limit));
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
        RoofCurves curves = curves(rng);
        RoofOrnaments ornaments = ornaments(rng);
        int past = shape() == RoofShape.ONION ? curves.bulge() : shape() == RoofShape.MUSHROOM ? reach + curves.bulge() : reach;
        return new RoofStyle(shape(), ridge == null ? RoofRidge.LONG : ridge, rise, past, flared, wall, battlements, curves, ornaments, false);
    }

    private RoofOrnaments ornaments(RNG rng) {
        int posts = finial == null ? RoofOrnaments.UNSET : Rolled.blocks(finial, 0, 0, PackLimits.MAX_FINIAL_HEIGHT, rng);
        int stripes = Rolled.blocks(ribs, 0, 0, PackLimits.MAX_ROOF_RIBS, rng);
        double turns = Rolled.number(twist, 0, -PackLimits.MAX_ROOF_TWIST, PackLimits.MAX_ROOF_TWIST, rng);
        int around = Rolled.blocks(turrets, 0, 0, PackLimits.MAX_ROOF_TURRETS, rng);
        return new RoofOrnaments(posts, crest, lanterns, stripes, turns, around, around == 0 ? 0 : rng.i(4));
    }

    private RoofCurves curves(RNG rng) {
        int bent = Rolled.blocks(bend, 0, 0, PackLimits.MAX_ROOF_BEND, rng);
        int tilted = Rolled.blocks(tilt, 0, 0, PackLimits.MAX_ROOF_TILT, rng);
        int swollen = Rolled.blocks(bulge, 0, 0, PackLimits.MAX_ROOF_BULGE, rng);
        int swept = Rolled.blocks(sweep, 0, 0, PackLimits.MAX_ROOF_SWEEP, rng);
        int sagging = Rolled.blocks(sag, 0, 0, PackLimits.MAX_ROOF_SAG, rng);
        double spotted = Rolled.number(spots, 0, 0, 1, rng);
        return new RoofCurves(bent, bent == 0 ? 0 : rng.i(4), tilted, tilted > 0 && rng.b(), swollen, swept, sagging, spotted, spotted == 0 ? 0 : rng.nextLong());
    }
}
