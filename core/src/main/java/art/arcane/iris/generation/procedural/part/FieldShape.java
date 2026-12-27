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
import art.arcane.volmlib.util.math.RNG;

import java.util.function.LongConsumer;

/**
 * A solid cut from noise: an envelope around an upright middle line, worn by layers, noise, flat cuts and holes, with
 * everything that would float left out.
 */
final class FieldShape implements PartShape {
    private final PartSpot base;
    private final FieldForm form;
    /** Null while nobody asked for it, which only happens where the blocks were not wanted. */
    private double[] summit;

    private FieldShape(PartSpot base, FieldForm form, double[] summit) {
        this.base = base;
        this.form = form;
        this.summit = summit;
    }

    /** Works out the solid standing on {@code spot} and places its blocks. */
    static FieldShape grow(PartField field, PartSpot spot, PartFill fill, RNG rng) {
        FieldForm form = FieldForm.of(field, spot, rng);
        int reach = form.reach();
        if (reach > PackLimits.MAX_PROCEDURAL_REACH) {
            throw new IllegalArgumentException("Field radius too large");
        }
        fill.canvas().sample(FieldGrid.volume(reach, form.layers()));
        int baseX = (int) Math.round(spot.origin()[0]);
        int baseY = (int) Math.round(spot.origin()[1]);
        int baseZ = (int) Math.round(spot.origin()[2]);
        if (fill.measures()) {
            double[] sides = form.sides();
            int end = baseY + form.direction() * (form.layers() - 1);
            fill.reach(baseX + Math.max(-reach, sides[0]), Math.min(baseY, end), baseZ + Math.max(-reach, sides[2]),
                    baseX + Math.min(reach, sides[1]), Math.max(baseY, end), baseZ + Math.min(reach, sides[3]));
            return new FieldShape(spot, form, null);
        }
        FieldGrid grid = solid(form, fill.canvas()::sample);
        grid.forEachSolid((x, y, z) -> {
            double along = (y + 0.5) / form.layers();
            double[] middle = form.middle(along);
            int blockY = baseY + form.direction() * y;
            fill.place(baseX + x, blockY, baseZ + z, form.edge(x, y, z), along, PartCanvas.Axis.Y,
                    new double[]{spot.origin()[0] + middle[0], blockY, spot.origin()[2] + middle[2]});
        });
        return new FieldShape(spot, form, summit(form, grid, spot));
    }

    private static FieldGrid solid(FieldForm form, LongConsumer sampled) {
        FieldGrid grid = new FieldGrid(form.reach(), form.layers());
        grid.solidify((x, y, z) -> form.isSolid(x, y, z));
        if (form.shell() > 0) {
            grid.hollow((int) Math.max(1, Math.round(form.shell())));
        }
        if (form.hasCracks()) {
            grid.carve(form::isCracked);
        }
        if (form.holes() > 0) {
            FieldPockets.carve(grid, form.holeSize(), form.holes(), form.shell(), form.pocketSeed(), sampled);
        }
        grid.settle();
        grid.dropLoose();
        return grid;
    }

    private static double[] summit(FieldForm form, FieldGrid grid, PartSpot spot) {
        int[] top = grid.summit();
        return top == null ? spot.origin().clone() : new double[]{Math.round(spot.origin()[0]) + top[0],
                Math.round(spot.origin()[1]) + form.direction() * top[1], Math.round(spot.origin()[2]) + top[2]};
    }

    /** {@code t} of the way up the middle line; the highest block at the top. */
    @Override
    public PartSpot spotAt(double t) {
        double[] heading = {0, form.direction(), 0};
        if (t >= 1) {
            if (summit == null) {
                summit = summit(form, solid(form, sampled -> { }), base);
            }
            return new PartSpot(summit.clone(), heading, 1, length(), base.outward());
        }
        double[] middle = form.middle(t);
        return new PartSpot(Vectors.add(base.origin(), new double[]{middle[0], form.direction() * middle[1], middle[2]}),
                heading, t, length(), base.outward());
    }

    @Override
    public double length() {
        return form.layers();
    }

    @Override
    public double defaultAt() {
        return TIP;
    }
}
