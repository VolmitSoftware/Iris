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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.structure.layout.Masonry.Stone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Draws the towers a wall is given when a pack names no objects for them. */
final class TowerDrawing {
    /** The least rise that leaves a room between the walk and the top. */
    static final int ROOM_RISE = 4;
    private static final int DOOR = 2;
    private static final int SLIT_BELOW = 4;
    /** About how many columns lie from one gap in the battlements of a round tower to the next. */
    private static final double GAP_SPACING = 3.5D;
    private static final double ROOF_PITCH = 1.6D;
    private static final double EAVES = 1.4D;
    private static final int POST_SPACING = 2;
    private static final int THRESHOLD = 1;

    private final WallDrawing wall;
    private final Masonry masonry;
    private final WallMaterials materials;
    private final WallTrace trace;

    TowerDrawing(WallDrawing wall, WallTrace trace) {
        this.wall = wall;
        this.trace = trace;
        this.masonry = wall.masonry;
        this.materials = wall.materials;
    }

    /** How far the uppermost floor of a tower is above the walk, for one that is {@code lower} blocks lower than the others. */
    static int rise(IrisLayoutWall settings, int lower) {
        int rise = settings.getTowers().getRise() - lower;
        return settings.getKind() == WallKind.PALISADE ? Math.max(rise, ROOM_RISE) : rise >= ROOM_RISE ? rise : 0;
    }

    /**
     * Draws one tower over whatever wall runs through it.
     *
     * @param level the height of the walk that leads through it
     * @param rise  how much higher its top is
     */
    void draw(WallTower tower, int level, int rise) {
        if (wall.settings.getKind() == WallKind.PALISADE) {
            drawTimber(tower, level, Math.max(rise, ROOM_RISE));
            return;
        }
        boolean hasRoom = rise >= ROOM_RISE;
        int top = hasRoom ? level + rise : level;
        LayoutBounds plot = tower.plot();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (!tower.contains(x, z)) {
                    continue;
                }
                boolean ring = tower.isRing(x, z);
                masonry.open(x, z, level + 1, level + Math.max(rise, ROOM_RISE) + DOOR);
                masonry.fill(x, z, wall.base(x, z), level - 1, materials.main());
                masonry.put(x, level, z, ring ? materials.trim() : materials.floor());
                if (!hasRoom) {
                    continue;
                }
                if (ring) {
                    masonry.fill(x, z, level + 1, top - 1, materials.main());
                    cutOpenings(tower, x, z, level);
                }
                masonry.put(x, top, z, ring ? materials.trim() : materials.floor());
            }
        }
        foot(tower, level);
        if (materials.roof() != null && hasRoom) {
            drawRoof(tower, top);
            return;
        }
        crown(tower, top, !hasRoom);
        if (hasRoom) {
            drawLadder(tower, level, top);
        }
    }

    /** Doors where the walk enters, slits to the outside, and recessed ones further down. */
    private void cutOpenings(WallTower tower, int x, int z, int level) {
        if (trace.isMiddle(x, z)) {
            if (wall.settings.getThickness() > 1) {
                masonry.open(x, z, level + 1, level + DOOR);
            }
            return;
        }
        boolean straight = x == tower.x() || z == tower.z();
        BlockFace side = tower.side(x, z);
        if (!straight || side == tower.inward()) {
            return;
        }
        if (side != ladderSide(tower)) {
            masonry.open(x, z, level + 2, level + 2);
        }
        if (level - SLIT_BELOW - 1 > wall.draft.ground(x, z) + 1) {
            masonry.open(x, z, level - SLIT_BELOW, level - SLIT_BELOW + 1);
        }
    }

    private void foot(WallTower tower, int level) {
        LayoutBounds around = tower.plot().grown(1);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                if (tower.isBeside(x, z) && trace.out(x, z) > 0 && !masonry.has(x, wall.draft.ground(x, z) + 1, z)) {
                    wall.foot(x, z, level, WallDrawing.against(x, z, tower::contains));
                }
            }
        }
    }

    /** Battlements all around the top; {@code entered} leaves them open where the walk enters. */
    private void crown(WallTower tower, int top, boolean entered) {
        boolean overhangs = wall.settings.isOverhang();
        List<WallCorner> ring = ring(tower, overhangs);
        for (int index = 0; index < ring.size(); index++) {
            int x = ring.get(index).x();
            int z = ring.get(index).z();
            if (entered && Math.abs(Math.round(trace.out(x, z))) <= wall.settings.getThickness() / 2) {
                continue;
            }
            boolean merlon = tower.round() ? isMerlon(index, ring.size()) : isMerlon(tower, x, z, overhangs ? tower.radius() + 1 : tower.radius());
            wall.battlement(x, z, top, merlon, overhangs, merlon, overhangs ? WallDrawing.against(x, z, tower::contains) : null);
        }
    }

    /** The same raised pieces on all four sides of a round tower, one of them in the middle of each. */
    private static boolean isMerlon(int index, int columns) {
        int quarter = columns / 4;
        int gaps = Math.max(1, (int) Math.round(quarter / GAP_SPACING));
        double place = Math.floorMod(index, quarter) * (double) gaps / quarter;
        return Math.abs(place - Math.floor(place) - 0.5D) * quarter / gaps > 0.5D;
    }

    private static boolean isMerlon(WallTower tower, int x, int z, int reach) {
        boolean isEnd = Math.abs(x - tower.x()) == reach;
        return WallParapet.isMerlon((isEnd ? z - tower.z() : x - tower.x()) + reach, 2 * reach + 1);
    }

    /** The outermost columns, or the ones beside them, in the order one walks around them, from the middle of one side on. */
    private static List<WallCorner> ring(WallTower tower, boolean beside) {
        List<WallCorner> ring = new ArrayList<>();
        LayoutBounds around = tower.plot().grown(1);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                if (beside ? tower.isBeside(x, z) : tower.isRing(x, z)) {
                    ring.add(new WallCorner(x, z));
                }
            }
        }
        ring.sort(Comparator.comparingDouble(column -> (StrictMath.atan2(column.z() - tower.z(), column.x() - tower.x()) + 2 * Math.PI) % (2 * Math.PI)));
        return ring;
    }

    private void drawLadder(WallTower tower, int level, int top) {
        BlockFace side = ladderSide(tower);
        int away = tower.radius() - 1;
        int x = tower.x() + side.stepX() * away;
        int z = tower.z() + side.stepZ() * away;
        masonry.fill(x, z, level + 1, top, materials.ladder().cut(BlockShape.facing(BlockForm.FULL, side.opposite())));
    }

    /** The side of the room with a wall for the ladder to hang on, where the walk does not enter. */
    private BlockFace ladderSide(WallTower tower) {
        for (int turn = 0; turn < 4; turn++) {
            BlockFace side = tower.inward().turned(turn);
            if (!trace.isMiddle(tower.x() + side.stepX() * tower.radius(), tower.z() + side.stepZ() * tower.radius())) {
                return side;
            }
        }
        return tower.inward();
    }

    /**
     * Leads a ladder up inside the tower to the walk, from a door at its foot that faces into the site.
     *
     * @return false, with nothing drawn, when no one gets to its foot
     */
    boolean drawWayUp(WallTower tower, int level, WallYard yard) {
        BlockFace in = tower.inward();
        int ringX = tower.x() + in.stepX() * tower.radius();
        int ringZ = tower.z() + in.stepZ() * tower.radius();
        int shaftX = ringX - in.stepX();
        int shaftZ = ringZ - in.stepZ();
        int beforeX = ringX + in.stepX();
        int beforeZ = ringZ + in.stepZ();
        int before = wall.draft.ground(beforeX, beforeZ);
        int yardGround = wall.draft.ground(beforeX + in.stepX(), beforeZ + in.stepZ());
        int floor = Math.max(before, Math.max(wall.draft.ground(ringX, ringZ), wall.draft.ground(shaftX, shaftZ)));
        if (wall.settings.getKind() != WallKind.STONE || tower.radius() < 2 || floor > before + THRESHOLD || Math.abs(yardGround - before) > THRESHOLD || floor + DOOR >= level - 1
                || !trace.isOpenYard(beforeX, beforeZ, wall.draft) || !trace.isOpenYard(beforeX + in.stepX(), beforeZ + in.stepZ(), wall.draft)
                || !yard.add(new WallCorner(beforeX, beforeZ), List.of())) {
            return false;
        }
        masonry.open(beforeX, beforeZ, before + 1, Math.max(floor, yardGround) + DOOR);
        masonry.open(ringX, ringZ, floor + 1, floor + DOOR);
        masonry.fill(shaftX, shaftZ, floor + 1, level, materials.ladder().cut(BlockShape.facing(BlockForm.FULL, in)));
        return true;
    }

    private void drawRoof(WallTower tower, int top) {
        LayoutBounds around = tower.plot().grown(1);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                double away = tower.away(x, z);
                if (away > tower.radius() + EAVES) {
                    continue;
                }
                int highest = roofHeight(tower, top, away);
                int lowest = Math.min(highest, roofHeight(tower, top, away + 1) + 1);
                masonry.fill(x, z, Math.max(top + (tower.contains(x, z) ? 1 : 0), lowest), highest, materials.roof());
                if (away > 0) {
                    masonry.put(x, highest, z, wall.stairs(materials.roof(), tower.side(x, z).opposite()));
                }
            }
        }
        int tip = roofHeight(tower, top, 0) + 1;
        masonry.fill(tower.x(), tower.z(), tip, tip + 1, materials.trim().cut(BlockShape.of(BlockForm.WALL)));
    }

    private static int roofHeight(WallTower tower, int top, double away) {
        return top + (int) Math.floor((tower.radius() + EAVES - away) * ROOF_PITCH);
    }

    /** A platform on posts over the walk, railed with stakes. */
    private void drawTimber(WallTower tower, int level, int rise) {
        int top = level + rise;
        boolean roofed = materials.roof() != null;
        LayoutBounds plot = tower.plot();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                boolean edgeX = x == plot.minX() || x == plot.maxX();
                boolean edgeZ = z == plot.minZ() || z == plot.maxZ();
                if (!masonry.has(x, level, z)) {
                    masonry.put(x, level, z, materials.floor());
                }
                masonry.open(x, z, level + 1, top + 1);
                masonry.put(x, top, z, materials.floor());
                if (edgeX && edgeZ) {
                    wall.post(x, z, level, wall.base(x, z), top + (roofed ? 3 : 2));
                } else if (edgeX || edgeZ) {
                    Stone rail = materials.main().cut(BlockShape.of(BlockForm.FENCE));
                    masonry.put(x, top + 1, z, rail);
                    if (trace.out(x, z) > 0 && !trace.isWall(x, z)) {
                        masonry.put(x, level + 1, z, rail);
                    }
                    boolean braced = (edgeX ? z - plot.minZ() : x - plot.minX()) % POST_SPACING == 0;
                    if (braced && !masonry.has(x, level - 1, z)) {
                        wall.post(x, z, level, wall.base(x, z), level - 1);
                    }
                }
            }
        }
        BlockFace in = tower.inward();
        int edgeX = tower.x() + in.stepX() * tower.radius();
        int edgeZ = tower.z() + in.stepZ() * tower.radius();
        BlockFace right = in.turned(1);
        BlockFace aside = trace.out(edgeX + right.stepX(), edgeZ + right.stepZ()) <= trace.out(edgeX - right.stepX(), edgeZ - right.stepZ()) ? right : right.opposite();
        int ladderX = edgeX + aside.stepX() * (tower.radius() - 1);
        int ladderZ = edgeZ + aside.stepZ() * (tower.radius() - 1);
        masonry.open(ladderX, ladderZ, top + 1, top + 1);
        masonry.fill(ladderX, ladderZ, level + 1, top, materials.ladder().cut(BlockShape.facing(BlockForm.FULL, aside.opposite())));
        if (roofed) {
            drawRoof(tower, top + 3);
        }
    }
}
