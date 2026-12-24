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

import art.arcane.iris.generation.procedural.BlockFace;

/** Builds the roof of a bay window that rises past the eaves, from its front into the slope of the house's roof. */
final class OrielRoof {
    private static final double STEEPEST = 2;

    private OrielRoof() {
    }

    /**
     * @param wing  the wing the bay window stands before
     * @param house the roof of that wing
     * @return the height of its highest block
     */
    static int draw(Mason mason, BuildBox plot, Oriel.Box top, BuildingWing wing, RoofDrawing house, RoofStyle look) {
        BlockFace out = top.run().out();
        boolean northSouth = out.stepZ() != 0;
        int middle = northSouth ? (wing.minZ() + wing.maxZ()) / 2 : (wing.minX() + wing.maxX()) / 2;
        int back = -Math.abs(middle - (northSouth ? top.run().startZ() : top.run().startX()));
        BuildBox under = new BuildBox(Math.min(top.x(top.start(), top.out()), top.x(top.end(), back)), 0, Math.min(top.z(top.start(), top.out()), top.z(top.end(), back)),
                Math.max(top.x(top.start(), top.out()), top.x(top.end(), back)), 0, Math.max(top.z(top.start(), top.out()), top.z(top.end(), back)));
        int firstY = top.storey().ceilingY() + 1;
        RoofShape shape = look.shape() == RoofShape.HIP || look.shape() == RoofShape.MANSARD ? RoofShape.HIP : RoofShape.GABLE;
        RoofDrawing roof = new RoofDrawing(mason, plot, new RoofStyle(shape, RoofRidge.LONG, Math.clamp(look.pitch(), 1, STEEPEST), 1, 0, 0, false));
        roof.add(RoofWing.square(under.minX(), under.minZ(), under.maxX(), under.maxZ(), firstY, !northSouth, false, false));
        roof.draw((x, y, z) -> y <= house.topY(x, z) || top.outOf(x, z) < back);
        for (int position = top.start(); position <= top.end(); position++) {
            for (int blocks = back; blocks <= top.out(); blocks++) {
                int x = top.x(position, blocks);
                int z = top.z(position, blocks);
                boolean edge = position == top.start() || position == top.end() || blocks == top.out();
                for (int y = Math.max(firstY, house.topY(x, z) + 1); edge && y < roof.undersideY(x, z); y++) {
                    if (!mason.has(x, y, z)) {
                        mason.full(x, y, z, BuildRole.GABLE);
                    }
                }
            }
        }
        return roof.highestY();
    }
}
