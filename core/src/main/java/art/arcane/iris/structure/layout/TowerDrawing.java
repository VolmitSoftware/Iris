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
import art.arcane.iris.generation.procedural.built.PartRoof;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import art.arcane.iris.structure.layout.Masonry.Stone;
import art.arcane.volmlib.util.math.RNG;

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
    private static final long LOOK_SALT = 577L;
    /** How much room somebody on the walk needs. */
    private static final int HEADROOM = 2;
    private static final int POST_SPACING = 2;
    /** How high the posts under the roof of a platform are. */
    private static final int POSTS = 3;
    private static final int THRESHOLD = 1;

    private final WallDrawing wall;
    private final Masonry masonry;
    private final WallMaterials materials;
    private final WallTrace trace;
    private final LayoutContext context;

    TowerDrawing(WallDrawing wall, WallTrace trace, LayoutContext context) {
        this.wall = wall;
        this.trace = trace;
        this.context = context;
        this.masonry = wall.masonry;
        this.materials = wall.materials;
    }

    /** How far the uppermost floor of a tower is above the walk. */
    static int rise(IrisLayoutWall settings, WallTower tower) {
        return settings.getKind() == WallKind.PALISADE ? Math.max(tower.rise(), ROOM_RISE) : tower.rise() >= ROOM_RISE ? tower.rise() : 0;
    }

    /** What the roof of a tower, or of both beside a gate, is drawn with. */
    RNG look(int x, int z) {
        return new RNG((long) (new LayoutNoise(context.seed() + LOOK_SALT).grain(x, z) * Long.MAX_VALUE));
    }

    /**
     * Draws one tower over whatever wall runs through it.
     *
     * @param level the height of the walk that leads through it
     * @param look  what its roof is drawn with
     */
    void draw(WallTower tower, int level, RNG look) {
        List<PartRoof> roofs = wall.settings.getTowers().getRoofs().stream().filter(roof -> holds(roof.when())).toList();
        PartRoof roof = roofs.isEmpty() ? null : roofs.size() == 1 ? roofs.getFirst() : roofs.get(look.i(roofs.size()));
        int rise = rise(wall.settings, tower);
        if (wall.settings.getKind() == WallKind.PALISADE) {
            drawTimber(tower, level, rise, roof, look);
            return;
        }
        boolean hasRoom = rise > 0;
        int top = level + rise;
        LayoutBounds plot = tower.plot();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (!tower.contains(x, z)) {
                    continue;
                }
                boolean ring = tower.isRing(x, z);
                masonry.open(x, z, level + 1, level + Math.max(tower.rise(), ROOM_RISE) + DOOR);
                masonry.fill(x, z, wall.base(x, z), level - 1, materials.main());
                masonry.put(x, level, z, ring ? materials.trim() : materials.floor());
                if (!hasRoom) {
                    continue;
                }
                if (ring) {
                    masonry.fill(x, z, level + 1, top - 1, materials.main());
                    cutOpenings(tower, x, z, level);
                }
                masonry.put(x, top, z, ring ? materials.trim() : roof != null ? materials.main() : materials.floor());
            }
        }
        foot(tower, level);
        if (roof != null && hasRoom) {
            cover(tower, top, level, roof, look);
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

    /** Whether the site is what a roof asks for. */
    private boolean holds(ProceduralCondition condition) {
        return condition == null || condition.suits(context.style().theme(), context.style().decay().orElse(0));
    }

    /** Raises a roof with its front to the outside over blocks that reach up to {@code top}. */
    private void cover(WallTower tower, int top, int level, PartRoof roof, RNG look) {
        TowerSite site = new TowerSite(wall, tower, top, (x, y, z) -> y <= level + HEADROOM && trace.isWall(x, z), this::holds);
        roof.cover(site.movedBy(tower.x(), 0, tower.z()).turned(tower.inward().opposite().quartersFrom(BlockFace.SOUTH)), tower.round(), eaves(tower), look);
        site.settle();
    }

    /** How far its eaves may reach. The roofs of two towers beside a gate do not meet. */
    private int eaves(WallTower tower) {
        return trace.gates().stream().anyMatch(gate -> gate.object() == null && Math.abs(gate.gate().sideways(tower.x(), tower.z())) <= gate.reach()
                && Math.abs(gate.gate().ahead(tower.x(), tower.z())) <= 1) ? Math.max(1, wall.settings.getGates().getWidth() / 2) : Integer.MAX_VALUE;
    }

    /** A platform on posts over the walk, railed with stakes. */
    private void drawTimber(WallTower tower, int level, int rise, PartRoof roof, RNG look) {
        int top = level + rise;
        boolean roofed = roof != null;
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
                    wall.post(x, z, level, wall.base(x, z), top + (roofed ? POSTS : POSTS - 1));
                } else if (edgeX || edgeZ) {
                    if (roofed) {
                        masonry.put(x, top + POSTS, z, materials.main().cut(BlockShape.facing(BlockForm.FULL, edgeX ? BlockFace.SOUTH : BlockFace.EAST)));
                    }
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
            cover(tower, top + POSTS, level, roof, look);
        }
    }
}
