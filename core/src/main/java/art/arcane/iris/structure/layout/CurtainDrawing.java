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
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.List;

/** Draws a wall between its towers: the masonry or the stakes, the walk, the battlements and the stairs up to it. */
final class CurtainDrawing {
    private static final int STAIR_WIDTH = 2;
    private static final int STAIR_SPACING = 44;
    private static final int STAIR_TRIES = 12;
    private static final int ARCH_RISE = 3;
    private static final int POST_SPACING = 4;
    /** How high masonry without a walk stands over the ground beside it at least. */
    private static final int PLUG_HEIGHT = 4;

    private final WallDrawing wall;
    private final Masonry masonry;
    private final WallMaterials materials;
    private final IrisLayoutWall settings;
    private final WallTrace trace;
    private final WallLevels levels;
    private final WallParapet parapet;
    /** The steps of the walk that stairs lead up to. */
    private final boolean[] landings;
    private final long seed;
    private WallYard yard;

    CurtainDrawing(WallDrawing wall, WallTrace trace, WallLevels levels, long seed) {
        this.wall = wall;
        this.masonry = wall.masonry;
        this.materials = wall.materials;
        this.settings = wall.settings;
        this.trace = trace;
        this.levels = levels;
        this.parapet = new WallParapet(trace, levels, settings.getThickness() / 2 + (settings.isOverhang() && settings.getKind() == WallKind.STONE ? 1 : 0));
        this.landings = new boolean[trace.line().length()];
        this.seed = seed;
    }

    void draw() {
        LayoutBounds area = trace.area();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (trace.isWall(x, z)) {
                    drawColumn(x, z);
                } else if (trace.plug(x, z) != null) {
                    drawPlug(x, z, trace.plug(x, z));
                } else if (trace.out(x, z) > 0 && trace.out(x, z) != WallLine.Nearest.FAR) {
                    drawFront(x, z);
                }
            }
        }
    }

    private void drawColumn(int x, int z) {
        int step = trace.step(x, z);
        WallParapet.Place place = parapet.at(x, z);
        int walk = levels.walk(step);
        int top = levels.top(step);
        int base = wall.terrain.isWater(x, z) ? archFoot(x, z, step) : wall.base(x, z);
        if (settings.getKind() == WallKind.PALISADE) {
            drawTimber(x, z, step, place, base);
            return;
        }
        masonry.fill(x, z, base, walk - 1, materials.main());
        BlockFace up = levels.climbs(step) == 0 ? null : trace.straight(step, levels.climbs(step));
        masonry.put(x, walk, z, wall.stairs(materials.floor(), up));
        if (place != null && !settings.isOverhang()) {
            masonry.fill(x, z, place.walk(), place.top(), materials.main());
            wall.battlement(x, z, place.top(), place.merlon(), false, false, null);
        }
    }

    /** Closes a gap with masonry that climbs from the walk on one side of it towards that on the other, unless it would stand too tall. */
    private void drawPlug(int x, int z, WallTrace.Plug plug) {
        int along = 1 + Math.floorMod(trace.step(x, z) - plug.first(), trace.line().length());
        int before = levels.walk(plug.first() - 1);
        int top = before + Math.round((float) (levels.walk(plug.first() + plug.length()) - before) * along / (plug.length() + 1));
        int lowest = wall.draft.ground(x, z);
        for (int[] side : WallDrawing.SIDES) {
            int ground = wall.draft.ground(x + side[0], z + side[1]);
            top = Math.max(top, ground + PLUG_HEIGHT);
            lowest = Math.min(lowest, ground);
        }
        if (top - lowest > WallPlanner.limit(settings)) {
            return;
        }
        if (settings.getKind() == WallKind.PALISADE) {
            wall.post(x, z, top, wall.base(x, z), top);
        } else {
            masonry.fill(x, z, wall.base(x, z), top - 1, materials.main());
            masonry.put(x, top, z, materials.trim());
        }
    }

    /** The column in front of the wall: its foot, and the battlements that stand out over it. */
    private void drawFront(int x, int z) {
        BlockShape against = settings.getKind() == WallKind.PALISADE ? null : WallDrawing.against(x, z, trace::isWall);
        if (against == null || trace.isOpen(trace.step(x, z))) {
            return;
        }
        WallParapet.Place place = parapet.at(x, z);
        int top = place == null ? levels.top(trace.step(x, z)) : place.top();
        wall.foot(x, z, top, WallDrawing.against(x, z, trace::isMasonry));
        if (settings.isOverhang() && place != null) {
            masonry.fill(x, z, place.walk() + 1, top, materials.main());
            wall.battlement(x, z, top, place.merlon(), place.walk() == top, place.braced(), against);
            if (place.walk() < top) {
                wall.corbel(x, z, place.walk(), place.braced(), against);
            }
        }
    }

    /** Where the wall crosses water it stands on an arch: the height its masonry starts at over the water. */
    private int archFoot(int x, int z, int step) {
        int before = 0;
        int after = 0;
        while (trace.isWet(step - before - 1)) {
            before++;
        }
        while (trace.isWet(step + after + 1)) {
            after++;
        }
        int rise = Math.min(ARCH_RISE, 1 + Math.min(before, after));
        return Math.min(wall.terrain.waterSurface(x, z) + 1 + rise, levels.level(step) - 1);
    }

    private void drawTimber(int x, int z, int step, WallParapet.Place place, int base) {
        int walk = levels.walk(step);
        if (place != null) {
            int stake = place.top() + 1 + (new LayoutNoise(seed).grain(x, z) < 0.55D ? 1 : 0);
            wall.post(x, z, walk, base, stake);
            masonry.put(x, stake + 1, z, materials.main().cut(BlockShape.of(BlockForm.FENCE)));
            return;
        }
        BlockFace up = levels.climbs(step) == 0 ? null : trace.straight(step, levels.climbs(step));
        masonry.put(x, walk, z, wall.stairs(materials.floor(), up));
        if (trace.isInner(x, z) && (step - trace.line().firstStep(trace.line().side(step))) % POST_SPACING == 0) {
            wall.post(x, z, walk, base, walk - 1);
        }
    }

    /** Leads stairs up to the walk beside every gate, and wherever the next ones would be far. No stretch of it is left without a way up. */
    void drawStairs(List<Integer> gateEnds, TowerDrawing towers) {
        if (!settings.isStairs() || settings.getThickness() < 2) {
            return;
        }
        yard = new WallYard(wall, trace);
        int length = trace.line().length();
        IntArrayList built = new IntArrayList();
        for (int index = 0; index < gateEnds.size(); index++) {
            int way = index % 2 == 0 ? -1 : 1;
            if (drawFlightNear(gateEnds.get(index) + way, way, STAIR_TRIES)) {
                built.add(gateEnds.get(index).intValue());
            }
        }
        for (int step = 0; step < length; step += STAIR_TRIES) {
            boolean far = true;
            for (int index = 0; index < built.size(); index++) {
                int away = Math.floorMod(step - built.getInt(index), length);
                far &= Math.min(away, length - away) >= STAIR_SPACING;
            }
            if (far && drawFlightNear(step, 1, STAIR_TRIES)) {
                built.add(step);
            }
        }
        boolean[] seen = new boolean[length];
        for (int step = 0; step < length; step++) {
            if (seen[step] || trace.isOpen(step)) {
                continue;
            }
            int from = step;
            while (step - from < length && !trace.isOpen(from - 1)) {
                from--;
            }
            int steps = 1;
            while (steps < length && !trace.isOpen(from + steps)) {
                steps++;
            }
            boolean reached = false;
            for (int along = 0; along < steps; along++) {
                seen[Math.floorMod(from + along, length)] = true;
                reached |= landings[Math.floorMod(from + along, length)];
            }
            if (!reached) {
                drawWayUp(from, steps, towers);
            }
        }
    }

    /** Finds some way up to a stretch of the walk that has none: stairs wherever they fit, then a ladder in a tower, then one against the wall. */
    private void drawWayUp(int from, int steps, TowerDrawing towers) {
        if (drawFlightNear(from, 1, steps) || drawFlightNear(from + steps - 1, -1, steps)) {
            return;
        }
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (Math.floorMod(spot.step() - from, trace.line().length()) < steps && spot.object() == null && towers.drawWayUp(spot.tower(), levels.level(spot.step()), yard)) {
                return;
            }
        }
        for (int along = 0; along < steps; along++) {
            if (drawLadder(from + along)) {
                return;
            }
        }
    }

    /** A ladder against the inside of the wall; false when the step has no room for one. */
    private boolean drawLadder(int step) {
        int walk = levels.walk(step);
        if (trace.span(step) != WallLevels.CURTAIN || levels.climbs(step) != 0) {
            return false;
        }
        for (WallCorner column : trace.inside(step, 1)) {
            for (int side = 0; side < WallDrawing.SIDES.length; side++) {
                int wallX = column.x() + WallDrawing.SIDES[side][0];
                int wallZ = column.z() + WallDrawing.SIDES[side][1];
                int ground = wall.draft.ground(column.x(), column.z());
                if (!trace.isWall(wallX, wallZ) || trace.step(wallX, wallZ) != Math.floorMod(step, trace.line().length()) || ground >= walk || masonry.has(column.x(), ground + 1, column.z())
                        || !trace.isOpenYard(column.x(), column.z(), wall.draft)
                        || !trace.isOpenYard(2 * column.x() - wallX, 2 * column.z() - wallZ, wall.draft)
                        || !yard.add(new WallCorner(2 * column.x() - wallX, 2 * column.z() - wallZ), List.of(column))) {
                    continue;
                }
                masonry.fill(wallX, wallZ, wall.base(wallX, wallZ), walk - 1, materials.main());
                masonry.fill(column.x(), column.z(), ground + 1, walk, materials.ladder().cut(BlockShape.facing(BlockForm.FULL, WallDrawing.FACES[side].opposite())));
                return true;
            }
        }
        return false;
    }

    /** Puts ladders where the walk is higher by more than one block than right before it, in the way of whoever walks along it. */
    void drawRungs() {
        List<WallCorner> middle = trace.middle();
        for (int index = 0; index < middle.size() && settings.getThickness() > 1; index++) {
            WallCorner here = middle.get(index);
            WallCorner next = middle.get((index + 1) % middle.size());
            int stepX = next.x() - here.x();
            int stepZ = next.z() - here.z();
            if (Math.abs(stepX) + Math.abs(stepZ) != 1 || Math.abs(walk(here) - walk(next)) <= 1) {
                continue;
            }
            WallCorner low = walk(here) < walk(next) ? here : next;
            WallCorner high = low == here ? next : here;
            for (int y = walk(low) + 1; y < walk(high); y++) {
                if (!masonry.has(high.x(), y, high.z())) {
                    masonry.put(high.x(), y, high.z(), materials.main());
                }
            }
            masonry.fill(low.x(), low.z(), walk(low) + 1, walk(high),
                    materials.ladder().cut(BlockShape.facing(BlockForm.FULL, WallDrawing.face(low.x() - high.x(), low.z() - high.z()))));
        }
    }

    /** The height of the walk on a column, in a tower too. */
    private int walk(WallCorner column) {
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (spot.tower().contains(column.x(), column.z())) {
                return levels.level(spot.step());
            }
        }
        return levels.walk(trace.step(column.x(), column.z()));
    }

    private boolean drawFlightNear(int step, int way, int tries) {
        for (int along = 0; along < tries; along++) {
            if (drawFlight(step + along * way, way)) {
                landings[Math.floorMod(step + along * way, landings.length)] = true;
                return true;
            }
        }
        return false;
    }

    /** One flight against the inside, going down along the wall from its landing at a step; false when there is no room. */
    private boolean drawFlight(int landing, int way) {
        int top = levels.walk(landing);
        int steps = 0;
        List<WallCorner> taken = new ArrayList<>();
        for (int down = 0; ; down++) {
            int step = landing + way * down;
            int height = top - Math.max(0, down - 1);
            if (trace.isOpen(step) || trace.span(step) != WallLevels.CURTAIN || trace.line().side(step) != trace.line().side(landing)
                    || levels.level(step) < height || down > 2 * settings.getHeight()) {
                return false;
            }
            List<WallCorner> columns = trace.inside(step, STAIR_WIDTH);
            if (columns.isEmpty()) {
                return false;
            }
            int lowest = Integer.MAX_VALUE;
            for (WallCorner column : columns) {
                if (!trace.isOpenYard(column.x(), column.z(), wall.draft) || wall.draft.isWay(column.x(), column.z())
                        || masonry.has(column.x(), wall.draft.ground(column.x(), column.z()) + 1, column.z())) {
                    return false;
                }
                lowest = Math.min(lowest, wall.draft.ground(column.x(), column.z()));
            }
            if (down > 0 && height <= lowest) {
                steps = down;
                if (!yard.add(columns.getFirst(), taken)) {
                    return false;
                }
                break;
            }
            taken.addAll(columns);
        }
        BlockFace up = trace.straight(landing, -way);
        for (int down = 0; down < steps; down++) {
            int height = top - Math.max(0, down - 1);
            for (WallCorner column : trace.inside(landing + way * down, STAIR_WIDTH)) {
                if (height > wall.draft.ground(column.x(), column.z())) {
                    masonry.fill(column.x(), column.z(), wall.base(column.x(), column.z()), height - 1,
                            settings.getKind() == WallKind.PALISADE ? materials.floor() : materials.main());
                    masonry.put(column.x(), height, column.z(), down == 0 ? materials.floor() : wall.stairs(materials.floor(), up));
                }
            }
        }
        return true;
    }
}
