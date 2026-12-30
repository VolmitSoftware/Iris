/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;

@Description("Places copies of a part around a center: columns in a causeway, peaks on an iceberg, shards on a crystal. Each copy leans away from the center unless its stem says otherwise.")
public final class PartCluster {
    static final double DEFAULT_RADIUS = 2;

    @Description("How many copies to place. BAYS fits the count from spacing instead. SURFACE places fewer when there is no room for more.")
    private ProceduralValue count = ProceduralValue.constant(5);

    @Description("How far sideways from the center copies are placed, in blocks. Unset, 2, or for SURFACE as far as the role reaches.")
    @Unset(value = UnsetValue.NUMBER, number = PartCluster.DEFAULT_RADIUS)
    private ProceduralValue radius;

    @Description("How the copies are laid out.")
    private ClusterLayout layout = ClusterLayout.RANDOM;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("The compass direction in degrees a LINE runs, the first copy of a RING or GOLDEN layout sits, or the front of a GRID or BAYS row looks. Unset, any direction.")
    @Unset(UnsetValue.RANDOM)
    private ProceduralValue facing;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_COPIES)
    @Description("How many rows a GRID has. Unset, as many as it has columns.")
    @Unset(UnsetValue.FITTED)
    private ProceduralValue rows;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Minimum bay width for BAYS (one block if unset), blocks between the copies of a GRID, or the least between any two for SURFACE. Unset, a GRID fills the radius.")
    @Unset(UnsetValue.FITTED)
    private ProceduralValue spacing;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Blocks to reserve at each end of a BAYS row for posts or corner trim.")
    private ProceduralValue margin = ProceduralValue.constant(0);

    public ProceduralValue margin() { return margin == null ? ProceduralValue.constant(0) : margin; }

    @LocalReference("materials[].role")
    @Description("The role SURFACE covers. Unset, everything placed so far.")
    private String on;

    @Description("The faces SURFACE covers.")
    private RuleFace face = RuleFace.ANY;

    @Description("How far each copy tilts away from the center, in degrees from straight up, or for SURFACE from straight out. A range gives each copy its own tilt; a curve runs from the center (0) to the edge (1).")
    private ProceduralValue tilt = ProceduralValue.constant(0);

    @Required
    @Description("The part each copy is made of.")
    private ProceduralPart part;

    public ProceduralValue count() {
        return count == null ? ProceduralValue.constant(5) : count;
    }

    public ProceduralValue radius() {
        return radius;
    }

    public ClusterLayout layout() {
        return layout == null ? ClusterLayout.RANDOM : layout;
    }

    public ProceduralValue facing() {
        return facing;
    }

    public ProceduralValue rows() {
        return rows;
    }

    public ProceduralValue spacing() {
        return spacing;
    }

    public String on() {
        return on;
    }

    public RuleFace face() {
        return face == null ? RuleFace.ANY : face;
    }

    public ProceduralValue tilt() {
        return tilt == null ? ProceduralValue.constant(0) : tilt;
    }

    public ProceduralPart part() {
        return part;
    }
}
