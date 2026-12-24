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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;

@Description("A solid cut from noise, standing on its spot. For eroded rock, layered cliffs, honeycomb and hollow masses. Nothing it leaves floats.")
public final class PartField {
    @MinNumber(PackLimits.MIN_PROCEDURAL_RADIUS)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS)
    @Description("How far it reaches from its middle, in blocks.")
    private ProceduralValue radius = ProceduralValue.constant(6);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_STEM_LENGTH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_STEM_LENGTH)
    @Description("How tall it is, in blocks. Below 0 it hangs down from its spot instead.")
    private ProceduralValue height = ProceduralValue.constant(8);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_PROFILE)
    @Description("Its width from its base (0) to its top (1), as a fraction of the radius. Unset, a boulder.")
    @Unset(UnsetValue.BOULDER)
    private ProceduralValue profile;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FIELD_STRETCH)
    @Description("How many times longer it is along its facing than across it.")
    private ProceduralValue stretch = ProceduralValue.constant(1);

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees it is stretched and leans toward. Unset, away from the center of its cluster or branch, or a random way.")
    @Unset(UnsetValue.OUTWARD)
    private ProceduralValue facing;

    @MinNumber(-PackLimits.MAX_PROCEDURAL_REACH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How far its top sits off to one side, in blocks.")
    private ProceduralValue lean = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How deep weather has cut into it, from 0 (smooth) to 1 (ragged, with overhangs and gullies).")
    private ProceduralValue erosion = ProceduralValue.constant(0.4);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How far apart the bumps and gullies of erosion are, in blocks.")
    private ProceduralValue scale = ProceduralValue.constant(5);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far hard rock layers stand out over soft ones, from 0 to 1.")
    private ProceduralValue ledges = ProceduralValue.constant(0);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How thick each rock layer is, in blocks, when it has ledges.")
    private ProceduralValue layer = ProceduralValue.range(2, 3);

    @MinNumber(-80)
    @MaxNumber(80)
    @Description("How steeply the rock layers tilt, in degrees.")
    private ProceduralValue dip = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of its surface has round pockets, from 0 to 1. 1 is a honeycomb.")
    private ProceduralValue holes = ProceduralValue.constant(0);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How wide each pocket is, in blocks.")
    private ProceduralValue holeSize = ProceduralValue.constant(3);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Hollows it out, leaving a wall this many blocks thick. 0 keeps it solid.")
    private ProceduralValue shell = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Steps its slopes into terraces this many blocks high. 0 or 1 leaves them smooth.")
    private ProceduralValue terraces = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FIELD_FACETS)
    @Description("How many flat faces it has, for angular boulders and crystals. 0 leaves it round.")
    private ProceduralValue facets = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FIELD_CRACKS)
    @Description("How many cracks split it. The piece beyond a crack may have sunk a little.")
    private ProceduralValue cracks = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far its foot is cut back so it overhangs, from 0 to 1. The side it rests on stays flat.")
    private ProceduralValue undercut = ProceduralValue.constant(0);

    public ProceduralValue radius() {
        return radius == null ? ProceduralValue.constant(6) : radius;
    }

    public ProceduralValue height() {
        return height == null ? ProceduralValue.constant(8) : height;
    }

    public ProceduralValue profile() {
        return profile;
    }

    public ProceduralValue stretch() {
        return stretch == null ? ProceduralValue.constant(1) : stretch;
    }

    public ProceduralValue facing() {
        return facing;
    }

    public ProceduralValue lean() {
        return lean == null ? ProceduralValue.constant(0) : lean;
    }

    public ProceduralValue erosion() {
        return erosion == null ? ProceduralValue.constant(0.4) : erosion;
    }

    public ProceduralValue scale() {
        return scale == null ? ProceduralValue.constant(5) : scale;
    }

    public ProceduralValue ledges() {
        return ledges == null ? ProceduralValue.constant(0) : ledges;
    }

    public ProceduralValue layer() {
        return layer == null ? ProceduralValue.range(2, 3) : layer;
    }

    public ProceduralValue dip() {
        return dip == null ? ProceduralValue.constant(0) : dip;
    }

    public ProceduralValue holes() {
        return holes == null ? ProceduralValue.constant(0) : holes;
    }

    public ProceduralValue holeSize() {
        return holeSize == null ? ProceduralValue.constant(3) : holeSize;
    }

    public ProceduralValue shell() {
        return shell == null ? ProceduralValue.constant(0) : shell;
    }

    public ProceduralValue terraces() {
        return terraces == null ? ProceduralValue.constant(0) : terraces;
    }

    public ProceduralValue facets() {
        return facets == null ? ProceduralValue.constant(0) : facets;
    }

    public ProceduralValue cracks() {
        return cracks == null ? ProceduralValue.constant(0) : cracks;
    }

    public ProceduralValue undercut() {
        return undercut == null ? ProceduralValue.constant(0) : undercut;
    }
}
