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

@Description("Branches that grow toward free space inside a crown, splitting where space opens up. For trees, roots, vines and coral: it grows up unless pitch points it down or sideways.")
public final class PartColony {
    @MinNumber(PackLimits.MIN_PROCEDURAL_RADIUS)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS)
    @Description("How far the crown reaches from its middle, in blocks.")
    private ProceduralValue radius = ProceduralValue.constant(6);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_STEM_LENGTH)
    @Description("How tall the crown is, in blocks, measured the way the colony grows.")
    private ProceduralValue height = ProceduralValue.constant(8);

    @Description("Steer branch growth at each step. Try X 0.25 for wind from the west or Y 0.2 for growth toward the light.")
    private PartOffset bias;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Steer branches away from occupied blocks of earlier parts. A positive value also excludes occupied targets and new branch centers.")
    private ProceduralValue avoidance = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Prefer crown targets under open sky in the object. At 1 only targets above earlier parts in their column attract branches.")
    private ProceduralValue sunlight = ProceduralValue.constant(0);

    public ProceduralValue avoidance() { return avoidance == null ? ProceduralValue.constant(0) : avoidance; }
    public ProceduralValue sunlight() { return sunlight == null ? ProceduralValue.constant(0) : sunlight; }

    @Description("Center of a space the crown grows around, in blocks relative to the tree base.")
    private PartOffset avoid;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Radius to keep clear of branch tips and their targets. Zero switches avoidance off.")
    private ProceduralValue clearance = ProceduralValue.constant(0);

    CrownInfluence influence(double[] base, art.arcane.volmlib.util.math.RNG rng) {
        double[] wind = bias == null ? new double[3] : bias.roll(rng);
        double[] center = avoid == null ? base : Vectors.add(base, avoid.roll(rng));
        return new CrownInfluence(wind[0], wind[1], wind[2], center[0], center[1], center[2], clearance.sample(rng, 0));
    }

    @Description("The form of the crown.")
    private ColonyCrown crown = ColonyCrown.ROUND;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_PROFILE)
    @Description("The width of the crown from its near end (0) to its far end (1), as a fraction of the radius. Set, it is used instead of the crown's form.")
    @Unset(value = UnsetValue.SETTING, setting = "crown")
    private ProceduralValue profile;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of the crown's middle stays free of twigs, from 0 to 1, for long bare branches that only fill out at the edge.")
    private ProceduralValue hollow = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Squeezes the crown into a fan, from 0 (round) to 1 (flat).")
    private ProceduralValue flatten = ProceduralValue.constant(0);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_REACH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How far the crown sits off to one side, in blocks, like a tree bent by wind.")
    private ProceduralValue sweep = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_STEM_LENGTH)
    @Description("How far the trunk grows before the crown starts, in blocks.")
    private ProceduralValue trunk = ProceduralValue.constant(4);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("The radius of the trunk at its base, in blocks. 0.5 is one block wide.")
    private ProceduralValue trunkRadius = ProceduralValue.constant(0.5);

    @MinNumber(PackLimits.MIN_PROCEDURAL_COLONY_TAPER)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_COLONY_TAPER)
    @Description("How thick branches stay as they split. At 1 a branch carrying half the tree is half as thick as the trunk; 2 is like most trees, 4 keeps even small limbs heavy.")
    private ProceduralValue taper = ProceduralValue.constant(2);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_COLONY_POINTS)
    @Description("How many spots in the crown the branches grow toward. More gives more and finer branches.")
    private ProceduralValue points = ProceduralValue.constant(80);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How close a branch gets to such a spot before it is done with it, in blocks. More leaves wider gaps between branches.")
    private ProceduralValue spacing = ProceduralValue.constant(2);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("How far away a branch notices such a spot, in blocks. Less makes it wander more. Unset, any distance.")
    @Unset(UnsetValue.NONE)
    private ProceduralValue reach;

    @MinNumber(-PackLimits.MAX_PROCEDURAL_COLONY_DROOP)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_COLONY_DROOP)
    @Description("How strongly branches hang, from the trunk (0) to the edge of the crown (1). 1 pulls them well down, below 0 turns them up.")
    private ProceduralValue droop = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How crooked the trunk and branches are, from 0 to 1.")
    private ProceduralValue gnarl = ProceduralValue.constant(0.15);

    @MinNumber(PackLimits.MIN_PROCEDURAL_PITCH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_PITCH)
    @Description("The angle in degrees above the horizon the colony grows toward: 90 is straight up, -90 straight down, 0 sideways. Unset, it carries on its parent's direction (up for a root part).")
    @Unset(UnsetValue.PARENT)
    private ProceduralValue pitch;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees the colony grows toward when pitch is set. Unset, its facing.")
    @Unset(value = UnsetValue.SETTING, setting = "facing")
    private ProceduralValue azimuth;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees the sweep goes and a fan lies along. Unset, away from the center of its cluster or branch, or a random way.")
    @Unset(UnsetValue.OUTWARD)
    private ProceduralValue facing;

    @Description("The part that grows at the tip of every branch, such as a clump of leaves. Values given as a curve run from the near end of the crown (0) to its far end (1).")
    private ProceduralPart part;

    public ProceduralValue radius() {
        return radius == null ? ProceduralValue.constant(6) : radius;
    }

    public ProceduralValue height() {
        return height == null ? ProceduralValue.constant(8) : height;
    }

    public ColonyCrown crown() {
        return crown == null ? ColonyCrown.ROUND : crown;
    }

    public ProceduralValue profile() {
        return profile;
    }

    public ProceduralValue hollow() {
        return hollow == null ? ProceduralValue.constant(0) : hollow;
    }

    public ProceduralValue flatten() {
        return flatten == null ? ProceduralValue.constant(0) : flatten;
    }

    public ProceduralValue sweep() {
        return sweep == null ? ProceduralValue.constant(0) : sweep;
    }

    public ProceduralValue trunk() {
        return trunk == null ? ProceduralValue.constant(4) : trunk;
    }

    public ProceduralValue trunkRadius() {
        return trunkRadius == null ? ProceduralValue.constant(0.5) : trunkRadius;
    }

    public ProceduralValue taper() {
        return taper == null ? ProceduralValue.constant(2) : taper;
    }

    public ProceduralValue points() {
        return points == null ? ProceduralValue.constant(80) : points;
    }

    public ProceduralValue spacing() {
        return spacing == null ? ProceduralValue.constant(2) : spacing;
    }

    public ProceduralValue reach() {
        return reach;
    }

    public ProceduralValue droop() {
        return droop == null ? ProceduralValue.constant(0) : droop;
    }

    public ProceduralValue gnarl() {
        return gnarl == null ? ProceduralValue.constant(0.15) : gnarl;
    }

    public ProceduralValue pitch() {
        return pitch;
    }

    public ProceduralValue azimuth() {
        return azimuth;
    }

    public ProceduralValue facing() {
        return facing;
    }

    public ProceduralPart part() {
        return part;
    }
}
