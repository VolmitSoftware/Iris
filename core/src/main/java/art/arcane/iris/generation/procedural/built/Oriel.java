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

import java.util.List;

/**
 * A column of bay windows that stands out of a wall.
 *
 * @param boxes  one for each floor, from the bottom up
 * @param roofed whether a roof of its own runs from the top one into that of the house
 */
record Oriel(List<Box> boxes, boolean roofed) {
    /**
     * One floor of it, a box before an opening in the wall.
     *
     * @param run   the stretch of wall as the rooms of the floor see it
     * @param start the corner post nearest to the start of the run
     * @param end   the other corner post
     * @param wall  blocks the outside of the wall reaches out from the run behind the box
     * @param out   blocks the front of the box stands out from the run
     * @param under rows it is carried by from below; 0 when it stands on the ground
     */
    record Box(StoreyPlan storey, WallRun run, int start, int end, int wall, int out, int under) {
        int x(int position, int blocks) {
            return run.x(position) + run.out().stepX() * blocks;
        }

        int z(int position, int blocks) {
            return run.z(position) + run.out().stepZ() * blocks;
        }

        int positionOf(int x, int z) {
            return (x - run.startX()) * run.along().stepX() + (z - run.startZ()) * run.along().stepZ();
        }

        /** Blocks a column stands out from the run. */
        int outOf(int x, int z) {
            return (x - run.startX()) * run.out().stepX() + (z - run.startZ()) * run.out().stepZ();
        }

        /** Whether the box, with {@code around} blocks beside and before it, takes up the column outside the wall. */
        boolean covers(int x, int z, int around) {
            int position = positionOf(x, z);
            int blocks = outOf(x, z);
            return position >= start - around && position <= end + around && blocks > wall - around && blocks <= out + around;
        }

        /** Whether the spot is in the box or in the opening behind it. */
        boolean contains(int x, int y, int z) {
            return y >= storey.floorY() && y <= storey.ceilingY() && isOver(x, z);
        }

        /** Whether the column runs through the box or the opening behind it. */
        boolean isOver(int x, int z) {
            int position = positionOf(x, z);
            int blocks = outOf(x, z);
            return position >= start && position <= end && blocks >= 0 && blocks <= out;
        }

        /** What of the wall the box takes the place of. */
        WallOpening opening() {
            return new WallOpening(WallOpening.Kind.ORIEL, run, start + 1, end - start - 1, storey.floorY() + 1, storey.height() - 1, null, false);
        }

        Box carriedBy(int rows) {
            return new Box(storey, run, start, end, wall, out, rows);
        }

        Box reaching(int blocks) {
            return new Box(storey, run, start, end, wall, blocks, under);
        }
    }

    Box top() {
        return boxes.getLast();
    }

    boolean contains(int x, int y, int z) {
        return boxes.stream().anyMatch(box -> box.contains(x, y, z));
    }

    /** Whether the small roof on its top takes the spot. */
    boolean isCappedAt(int x, int y, int z) {
        int above = y - top().storey().ceilingY();
        return !roofed && above > 0 && above <= top().out() - top().wall() && top().isOver(x, z);
    }

    /** Whether the spot is in it or before its glass, which eaves would hide. */
    boolean cutsEaves(int x, int y, int z) {
        return boxes.stream().anyMatch(box -> {
            int beside = box.out() - box.wall() > 1 ? 1 : 0;
            return y >= box.storey().floorY() && y <= box.storey().ceilingY() && box.outOf(x, z) >= 0
                    && box.positionOf(x, z) >= box.start() - beside && box.positionOf(x, z) <= box.end() + beside;
        });
    }
}
