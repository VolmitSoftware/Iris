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

import art.arcane.volmlib.util.math.RNG;

/**
 * How one part writes its blocks: the mode it combines with, and the density that thins it.
 *
 * @param joined whether its blocks are joined to those they meet at an edge or corner; false lets them float, null when nothing says so
 */
record PartFill(PartCanvas canvas, PartMode mode, int role, double density, PartPattern pattern, double scale,
                double falloff, long seed, Boolean joined) {
    static PartFill of(PartCanvas canvas, ProceduralPart part, int role, Boolean joined, double parentT, RNG rng) {
        double density = part.density().sample(rng, parentT);
        double scale = part.scale().sample(rng, parentT);
        double falloff = part.falloff().sample(rng, parentT);
        return new PartFill(canvas, part.mode(), role, density, part.pattern(), scale, falloff, rng.nextLong(), joined);
    }

    PartFill withRole(int painted) {
        return painted == role ? this : new PartFill(canvas, mode, painted, density, pattern, scale, falloff, seed, joined);
    }

    /**
     * Places the block if the density lets it; {@code edge} is how far toward the shape's edge it is, from 0 at the
     * center to 1 at the edge, for the falloff. Returns whether it is there now and was not before.
     */
    boolean place(int x, int y, int z, double edge, double along, PartCanvas.Axis axis) {
        double chance = density;
        if (falloff > 0) {
            chance *= Math.pow(Math.max(0, 1 - edge), falloff);
        }
        if (!PartNoise.passes(pattern, chance, scale, x, y, z, seed)) {
            return false;
        }
        if (!canvas.place(x, y, z, mode, new PartCanvas.Cell(role, (float) along, axis, canvas.stands().current()))) {
            return false;
        }
        if (Boolean.FALSE.equals(joined)) {
            canvas.letFloat(PartCanvas.key(x, y, z));
        }
        return true;
    }

    /** Places the block like {@link #place(int, int, int, double, double, PartCanvas.Axis)}, drawn from the point {@code middle} on the part's middle line. */
    void place(int x, int y, int z, double edge, double along, PartCanvas.Axis axis, double[] middle) {
        if (place(x, y, z, edge, along, axis) && Boolean.TRUE.equals(joined)) {
            canvas.join(PartCanvas.key(x, y, z), middle);
        }
    }
}
