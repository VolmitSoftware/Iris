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

import java.util.List;

/** Draws bay windows: posts and glass on three sides, a carved foot or a base below, small roofs between the floors. */
final class OrielDrawing {
    /** Takes note of a spot right before a pane. */
    interface Glass {
        void before(int x, int y, int z);
    }

    /** The least height of a floor with a row of wall under the glass. */
    private static final int WITH_PANEL = 4;
    private static final int WITH_MULLION = 5;

    private final BuildingStyle style;
    private final BuildingPlan plan;
    private final Mason mason;
    private final CurvedWalls.Free free;
    private final Glass glass;
    private final BuildRole posts;

    OrielDrawing(BuildingStyle style, BuildingPlan plan, Mason mason, CurvedWalls.Free free, Glass glass) {
        this.style = style;
        this.plan = plan;
        this.mason = mason;
        this.free = free;
        this.glass = glass;
        this.posts = style.frame() == BuildingFrame.TIMBER || style.frame() == BuildingFrame.CORNERS ? BuildRole.FRAME : BuildRole.TRIM;
    }

    void draw(Oriel oriel) {
        List<Oriel.Box> boxes = oriel.boxes();
        boxes.forEach(this::drawBox);
        for (Oriel.Box box : boxes) {
            if (box.storey().level() == 0) {
                drawBase(box);
            } else {
                carry(box);
            }
        }
        boxes.stream().filter(box -> box != oriel.top() || !oriel.roofed()).forEach(this::drawEaves);
        if (!oriel.roofed()) {
            drawCap(oriel.top());
        }
    }

    private void drawBox(Oriel.Box box) {
        StoreyPlan storey = box.storey();
        for (int y = storey.floorY(); y <= storey.ceilingY(); y++) {
            boolean slab = y == storey.floorY() || y == storey.ceilingY();
            for (int position = box.start(); position <= box.end(); position++) {
                boolean side = position == box.start() || position == box.end();
                for (int out = 0; out <= box.out(); out++) {
                    int x = box.x(position, out);
                    int z = box.z(position, out);
                    boolean wall = out <= box.wall() && (plan.layers() == null || plan.layers().covers(x, y, z));
                    boolean ring = side || out == box.out();
                    if (slab) {
                        if (!wall || !mason.has(x, y, z)) {
                            drawSlab(box, position, y, out, ring && out > box.wall());
                        }
                    } else if (!ring) {
                        mason.room(x, y, z);
                    } else if (!wall) {
                        drawSide(box, position, y, out);
                    }
                }
            }
        }
    }

    private void drawSlab(Oriel.Box box, int position, int y, int out, boolean ring) {
        BuildRole role = !ring ? BuildRole.FLOOR : box.storey().level() == 0 && y == box.storey().floorY() ? BuildRole.FOUNDATION : posts;
        mason.beam(box.x(position, out), y, box.z(position, out), role, out == box.out() ? box.run().along() : box.run().out());
    }

    /** One block of its three sides: a post at the corners, wall in the lowest row and glass over it. */
    private void drawSide(Oriel.Box box, int position, int y, int out) {
        int x = box.x(position, out);
        int z = box.z(position, out);
        StoreyPlan storey = box.storey();
        boolean side = position == box.start() || position == box.end();
        int width = box.end() - box.start() + 1;
        boolean mullion = width >= WITH_MULLION && width % 2 == 1 && position == (box.start() + box.end()) / 2;
        if (side && (out == box.out() || out <= box.wall()) || mullion) {
            mason.beam(x, y, z, side && out <= box.wall() ? wallOf(storey) : posts, BlockFace.UP);
        } else if (storey.height() >= WITH_PANEL && y == storey.floorY() + 1) {
            mason.full(x, y, z, wallOf(storey));
        } else {
            mason.put(x, y, z, BuildRole.WINDOW, BlockShape.of(BlockForm.PANE));
            BlockFace before = !side ? box.run().out() : position == box.start() ? box.run().along().opposite() : box.run().along();
            glass.before(x + before.stepX(), y, z + before.stepZ());
        }
    }

    private static BuildRole wallOf(StoreyPlan storey) {
        return storey.level() > 0 ? BuildRole.UPPER : BuildRole.WALL;
    }

    /** The ground under a box on the ground floor. */
    private void drawBase(Oriel.Box box) {
        for (int position = box.start(); position <= box.end(); position++) {
            for (int out = box.wall() + 1; out <= box.out(); out++) {
                for (int y = -1; y < box.storey().floorY(); y++) {
                    mason.full(box.x(position, out), y, box.z(position, out), BuildRole.FOUNDATION);
                }
            }
        }
    }

    /** Stones under a box, each row of them a block narrower than the one over it. */
    private void carry(Oriel.Box box) {
        BlockFace back = box.run().out().opposite();
        BlockFace along = box.run().along();
        for (int row = 1; row <= box.under(); row++) {
            int y = box.storey().floorY() - row;
            int narrower = Math.min(row - 1, (box.end() - box.start()) / 2);
            int first = box.start() + narrower;
            int last = box.end() - narrower;
            int front = Math.max(box.wall() + 1, box.out() - row + 1);
            for (int position = first; position <= last; position++) {
                boolean end = last - first >= 2 && (position == first || position == last);
                for (int out = 0; out <= front; out++) {
                    int x = box.x(position, out);
                    int z = box.z(position, out);
                    if (!free.at(x, y, z) || !mason.has(x, y + 1, z)) {
                        continue;
                    }
                    if (end && out < front || end && front == box.wall() + 1) {
                        mason.stairsUnder(x, y, z, BuildRole.TRIM, position == first ? along : along.opposite());
                    } else if (out == front && (front > box.wall() + 1 || row == box.under())) {
                        mason.stairsUnder(x, y, z, BuildRole.TRIM, back);
                    } else {
                        mason.full(x, y, z, BuildRole.TRIM);
                    }
                }
            }
        }
    }

    /** A row of roof all around the top of a box. */
    private void drawEaves(Oriel.Box box) {
        int y = box.storey().ceilingY();
        BlockFace along = box.run().along();
        for (int position = box.start() - 1; position <= box.end() + 1; position++) {
            boolean beside = position < box.start() || position > box.end();
            for (int out = beside ? box.wall() + 1 : box.out() + 1; out <= box.out() + 1; out++) {
                if (free.at(box.x(position, out), y, box.z(position, out))) {
                    mason.stairs(box.x(position, out), y, box.z(position, out), BuildRole.ROOF, out > box.out() ? box.run().out().opposite() : position < box.start() ? along : along.opposite());
                }
            }
        }
    }

    /** A sloping roof on the topmost box, against the wall behind it. */
    private void drawCap(Oriel.Box box) {
        BlockFace along = box.run().along();
        for (int row = 1; row <= box.out() - box.wall(); row++) {
            int y = box.storey().ceilingY() + row;
            int front = box.out() - row + 1;
            for (int position = box.start() + row - 1; position <= box.end() - row + 1; position++) {
                boolean end = position == box.start() + row - 1 || position == box.end() - row + 1;
                for (int out = 1; out <= front; out++) {
                    int x = box.x(position, out);
                    int z = box.z(position, out);
                    if (!free.at(x, y, z) || !mason.has(x, y - 1, z)) {
                        continue;
                    }
                    if (out == front || end) {
                        mason.stairs(x, y, z, BuildRole.ROOF, out == front ? box.run().out().opposite() : position < (box.start() + box.end()) / 2D ? along : along.opposite());
                    } else {
                        mason.full(x, y, z, BuildRole.ROOF);
                    }
                }
            }
        }
    }
}
