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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Where a wall, its towers, its gates and its moat stand, seen from above. Decided without looking at any height but the water's. */
final class WallTrace {
    /** Free blocks between a wall and its moat. */
    static final int BERM = 1;
    private static final int LONGEST_STUB = 8;
    /** The widest gap that plain masonry closes. */
    private static final int LONGEST_PLUG = 16;
    private static final byte FREE = 0;
    private static final byte WALL = 1;
    private static final byte BESIDE = 2;
    private static final byte TOWER = 3;
    private static final byte GATE = 4;
    private static final byte MOAT = 5;

    private final LayoutTerrain terrain;
    private final IrisLayoutWall settings;
    private final WallPlanner.Held held;
    private final WallLine line;
    private final LayoutBounds area;
    private final WallLine.Nearest nearest;
    private final List<GateSpot> gates = new ArrayList<>();
    private final List<TowerSpot> towers = new ArrayList<>();
    private final int[] spans;
    private final boolean[] wet;
    private final boolean[] open;
    /** What closes the gap at every step, or null. */
    private final Plug[] plugs;
    private final List<WallCorner> middle = new ArrayList<>();
    private final LongOpenHashSet middleColumns = new LongOpenHashSet();
    private final List<List<WallCorner>> inner = new ArrayList<>();
    private final byte[] marks;
    /** The tower drawn on every column, or null. */
    private final WallTower[] standing;
    private final double[] moatDepth;
    private final int eaves;

    /** @param reach how far the gate goes to either side of its middle, {@code back} into the site and {@code front} out of it */
    record GateSpot(WallGate gate, int step, int reach, int back, int front, PieceDraw.Option object) {
    }

    record TowerSpot(WallTower tower, int step, PieceDraw.Option object) {
    }

    /**
     * A narrow gap at a cliff, closed with masonry that has no walk over it. Worn walls have none.
     *
     * @param first the first open step
     */
    record Plug(int first, int length) {
    }

    /** @param cliffs columns the wall ends beside, because it can not stand there */
    WallTrace(LayoutContext context, IrisLayoutWall settings, List<WallCorner> corners, List<WallGate> roads, WallPlanner.Held held, LongOpenHashSet cliffs, WallPlaces.Lead lead) {
        this.terrain = context.terrain();
        this.settings = settings;
        this.held = held;
        eaves = settings.getTowers().eaves();
        WallPlaces places = new WallPlaces(context, settings, corners, roads, held, cliffs, lead);
        area = places.area();
        line = places.line();
        nearest = line.nearest(area, outside(settings, context.pieces()) + 2);
        spans = new int[line.length()];
        open = new boolean[line.length()];
        wet = new boolean[line.length()];
        for (int step = 0; step < line.length(); step++) {
            open[step] = places.isOpen(line.x(step), line.z(step));
        }
        markWet();
        int radius = towerRadius(settings, new PieceDraw(settings.getTowers().getObjects(), context.pieces()));
        openOverWater();
        closeGaps(cliffs, radius + 1);
        for (GateSpot spot : places.gates()) {
            gates.add(new GateSpot(spot.gate(), nearest.step(spot.gate().x(), spot.gate().z()), spot.reach(), spot.back(), spot.front(), spot.object()));
        }
        for (TowerSpot spot : places.towers()) {
            towers.add(new TowerSpot(spot.tower(), nearest.step(spot.tower().x(), spot.tower().z()), spot.object()));
        }
        numberSpans();
        closeTowers();
        trimEnds();
        dropLonely(WallPlaces.shortest(settings, radius));
        plugs = context.style().decay().orElse(0) > 0 ? new Plug[line.length()] : plugs();
        for (int step = 0; step < line.length(); step++) {
            if (!open[step] && area.contains(line.x(step), line.z(step))) {
                middle.add(new WallCorner(line.x(step), line.z(step)));
                middleColumns.add(GroundWorks.key(line.x(step), line.z(step)));
            }
        }
        marks = new byte[area.width() * area.depth()];
        standing = new WallTower[marks.length];
        moatDepth = new double[settings.getMoat() == null ? 0 : marks.length];
        mark();
    }

    /** How far outside the corners a wall may reach, with its towers, gates and moat. */
    static int outside(IrisLayoutWall settings, PieceCatalog pieces) {
        return widest(settings, pieces) + 1 + settings.getTowers().eaves() + (settings.getMoat() == null ? 0 : BERM + settings.getMoat().getWidth() + 1);
    }

    /** How far its widest part reaches to either side of its middle. */
    static int widest(IrisLayoutWall settings, PieceCatalog pieces) {
        return Math.max(settings.getThickness() / 2, Math.max(towerRadius(settings, new PieceDraw(settings.getTowers().getObjects(), pieces)),
                Math.max(GateDrawing.front(settings), new PieceDraw(settings.getGates().getObjects(), pieces).depth() / 2)));
    }

    static int towerRadius(IrisLayoutWall settings, PieceDraw objects) {
        return !objects.isEmpty() ? Math.max(objects.width(), objects.depth()) / 2
                : settings.getTowers().getShape() == WallTowerShape.NONE ? 0 : settings.getTowers().widestRadius();
    }

    private void markWet() {
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (isLine(x, z) && terrain.isWater(x, z)) {
                    wet[nearest.step(x, z)] = true;
                }
            }
        }
    }

    /** Leaves the wall out where its steps would wade further than an arch reaches. */
    private void openOverWater() {
        for (int step = 0; step < line.length(); step++) {
            if (!isWet(step) || isWet(step - 1)) {
                continue;
            }
            int end = step;
            while (isWet(end + 1) && end - step < line.length()) {
                end++;
            }
            for (int along = step; along <= end && end - step >= WallPlaces.MAX_ARCH; along++) {
                open[wrapped(along)] = true;
            }
        }
    }

    /** Closes the gaps that the steps lead the wall around, so that neither water nor a cliff is in its way there. */
    private void closeGaps(LongOpenHashSet cliffs, int beside) {
        for (int step = 0; step < line.length(); step++) {
            if (!open[step] || open[wrapped(step - 1)]) {
                continue;
            }
            int end = step;
            boolean isBarred = false;
            while (open[wrapped(end)]) {
                isBarred |= isWet(end) || isBesideCliff(end, cliffs, beside);
                end++;
            }
            for (int along = step; along < end && !isBarred; along++) {
                open[wrapped(along)] = false;
            }
        }
    }

    private boolean isBesideCliff(int step, LongOpenHashSet cliffs, int beside) {
        for (int x = line.x(step) - beside; x <= line.x(step) + beside && !cliffs.isEmpty(); x++) {
            for (int z = line.z(step) - beside; z <= line.z(step) + beside; z++) {
                if (cliffs.contains(GroundWorks.key(x, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isLine(int x, int z) {
        double out = nearest.out(x, z);
        return out > -settings.getThickness() / 2D && out <= settings.getThickness() / 2D;
    }

    /** Lets the wall run through all of every tower it reaches at all, and leaves out the towers it does not. */
    private void closeTowers() {
        boolean[] reached = new boolean[towers.size() + gates.size()];
        for (int step = 0; step < line.length(); step++) {
            if (!open[step] && spans[step] != WallLevels.CURTAIN) {
                reached[spans[step]] = true;
            }
        }
        for (int step = 0; step < line.length(); step++) {
            open[step] &= spans[step] == WallLevels.CURTAIN || !reached[spans[step]];
        }
        towers.removeIf(spot -> open[spot.step()]);
        numberSpans();
    }

    private void numberSpans() {
        Arrays.fill(spans, WallLevels.CURTAIN);
        for (int index = 0; index < towers.size(); index++) {
            TowerSpot spot = towers.get(index);
            for (int step = 0; step < line.length(); step++) {
                if (spot.tower().contains(line.x(step), line.z(step))) {
                    spans[step] = index;
                }
            }
        }
        for (int index = 0; index < gates.size(); index++) {
            GateSpot spot = gates.get(index);
            for (int step = spot.step() - spot.reach(); step <= spot.step() + spot.reach(); step++) {
                spans[wrapped(step)] = towers.size() + index;
            }
        }
    }

    /** Leaves out what sticks out of the last tower before a gap, and scraps between two gaps. */
    private void trimEnds() {
        for (int step = 0; step < line.length(); step++) {
            if (!open[step] && open[wrapped(step - 1)]) {
                trim(step, 1);
            }
            if (!open[step] && open[wrapped(step + 1)]) {
                trim(step, -1);
            }
        }
    }

    private void trim(int end, int way) {
        int stub = 0;
        while (stub <= LONGEST_STUB && !open[wrapped(end + way * stub)] && spans[wrapped(end + way * stub)] == WallLevels.CURTAIN) {
            stub++;
        }
        for (int step = 0; step < stub && stub <= LONGEST_STUB; step++) {
            open[wrapped(end + way * step)] = true;
        }
    }

    /**
     * Leaves out what stands between two gaps with next to no wall to it.
     *
     * @param shortest how many steps are worth building
     */
    private void dropLonely(int shortest) {
        for (int step = 0; step < line.length(); step++) {
            if (open[step] || !open[wrapped(step - 1)]) {
                continue;
            }
            int end = step;
            int curtain = 0;
            boolean isGate = false;
            while (!open[wrapped(end)]) {
                curtain += span(end) == WallLevels.CURTAIN ? 1 : 0;
                isGate |= isGate(end);
                end++;
            }
            if (isGate || curtain > LONGEST_STUB && end - step >= shortest) {
                continue;
            }
            for (int along = step; along < end; along++) {
                open[wrapped(along)] = true;
            }
            int from = step;
            int length = end - step;
            towers.removeIf(spot -> Math.floorMod(spot.step() - from, line.length()) < length);
            numberSpans();
        }
    }

    private Plug[] plugs() {
        Plug[] plugs = new Plug[line.length()];
        for (int step = 0; step < line.length(); step++) {
            if (!open[step] || open[wrapped(step - 1)]) {
                continue;
            }
            int length = 1;
            while (open[wrapped(step + length)]) {
                length++;
            }
            for (int along = 0; along < length && length <= LONGEST_PLUG && isDryGap(step, length); along++) {
                plugs[wrapped(step + along)] = new Plug(step, length);
            }
        }
        return plugs;
    }

    /** Whether masonry can stand on every column of the line along those steps. */
    private boolean isDryGap(int first, int length) {
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (isLine(x, z) && Math.floorMod(nearest.step(x, z) - first, line.length()) < length && (terrain.isWater(x, z) || !terrain.suits(x, z) || held.isHeld(x, z))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether the wall ends at a tower. */
    boolean isEnd(TowerSpot spot) {
        int reach = spot.tower().radius() + 1;
        for (int step = spot.step() - reach; step <= spot.step() + reach; step++) {
            if (isOpen(step)) {
                return true;
            }
        }
        return false;
    }

    /** How far the wall sticks out where a tower stands: the longer side of its corner, or 0 on a run or in a notch. */
    int sticksOut(TowerSpot spot) {
        int side = line.side(spot.step());
        return line.firstStep(side) == Math.floorMod(spot.step(), line.length()) && line.sticksOut(side) ? line.longer(side) : 0;
    }

    /** Stands with none but these of its towers. */
    void keep(List<TowerSpot> kept) {
        towers.clear();
        towers.addAll(kept);
        towers.sort(Comparator.comparingInt(TowerSpot::step));
        numberSpans();
        Arrays.fill(marks, FREE);
        Arrays.fill(standing, null);
        Arrays.fill(moatDepth, 0);
        inner.clear();
        mark();
    }

    private void mark() {
        int beside = settings.getThickness() / 2 + 1;
        for (int side = 0; side < line.length(); side++) {
            inner.add(new ArrayList<>());
        }
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                double out = nearest.out(x, z);
                if (out == WallLine.Nearest.FAR || open[nearest.step(x, z)] && plugs[nearest.step(x, z)] == null) {
                    continue;
                }
                if (isLine(x, z)) {
                    marks[index(x, z)] = WALL;
                } else if (Math.abs(out) < beside + 0.5D) {
                    marks[index(x, z)] = BESIDE;
                }
                if (out < 0 && !isLine(x, z) && out > -beside - 3) {
                    inner.get(nearest.step(x, z)).add(new WallCorner(x, z));
                }
            }
        }
        for (TowerSpot spot : towers) {
            LayoutBounds around = spot.tower().plot().grown(1);
            markAll(around, (x, z) -> spot.object() != null || spot.tower().contains(x, z) ? TOWER : spot.tower().isBeside(x, z) ? BESIDE : FREE);
            for (int x = around.minX(); x <= around.maxX() && spot.object() == null; x++) {
                for (int z = around.minZ(); z <= around.maxZ(); z++) {
                    if (area.contains(x, z) && spot.tower().contains(x, z) && standing[index(x, z)] == null) {
                        standing[index(x, z)] = spot.tower();
                    }
                }
            }
        }
        for (GateSpot spot : gates) {
            LayoutBounds around = new LayoutBounds(spot.gate().x(), spot.gate().z(), spot.gate().x(), spot.gate().z()).grown(spot.reach() + spot.front() + spot.back() + 2);
            markAll(around, (x, z) -> Math.abs(spot.gate().sideways(x, z)) <= spot.reach() + 1 && spot.gate().ahead(x, z) >= -spot.back() - 1
                    && spot.gate().ahead(x, z) <= spot.front() + 1 ? GATE : FREE);
        }
        if (settings.getMoat() != null) {
            markMoat(settings.getMoat().getWidth());
        }
    }

    private interface Marker {
        byte mark(int x, int z);
    }

    private void markAll(LayoutBounds columns, Marker marker) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                byte mark = area.contains(x, z) ? marker.mark(x, z) : FREE;
                if (mark != FREE && marks[index(x, z)] < mark) {
                    marks[index(x, z)] = mark;
                }
            }
        }
    }

    /** Runs around everything that stands, at the same distance. */
    private void markMoat(int width) {
        int reach = BERM + width;
        byte[] taken = marks.clone();
        double[][] distances = new double[reach + 1][reach + 1];
        for (int along = 0; along <= reach; along++) {
            for (int across = 0; across <= reach; across++) {
                distances[along][across] = Math.hypot(along, across);
            }
        }
        int[] along = alongRows(taken, reach);
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                double out = nearest.out(x, z);
                if (taken[index(x, z)] != FREE || out <= 0 || out == WallLine.Nearest.FAR || open[nearest.step(x, z)] && plugs[nearest.step(x, z)] == null || terrain.isWater(x, z)) {
                    continue;
                }
                double away = Double.MAX_VALUE;
                for (int beside = Math.max(area.minX(), x - reach); beside <= Math.min(area.maxX(), x + reach); beside++) {
                    if (along[index(beside, z)] <= reach) {
                        away = Math.min(away, distances[Math.abs(beside - x)][along[index(beside, z)]]);
                    }
                }
                if (away > BERM + 0.5D && away <= reach + 0.5D) {
                    marks[index(x, z)] = MOAT;
                    moatDepth[index(x, z)] = Math.min(away - BERM, reach + 1 - away);
                }
            }
        }
    }

    /** How far every column is from the nearest taken one with the same x, or more than {@code reach}. */
    private int[] alongRows(byte[] taken, int reach) {
        int[] along = new int[taken.length];
        int depth = area.depth();
        for (int index = 0; index < taken.length; index++) {
            along[index] = taken[index] != FREE ? 0 : index % depth == 0 ? reach + 1 : Math.min(reach + 1, along[index - 1] + 1);
        }
        for (int index = taken.length - 1; index >= 0; index--) {
            along[index] = index % depth == depth - 1 ? along[index] : Math.min(along[index], along[index + 1] + 1);
        }
        return along;
    }

    private int index(int x, int z) {
        return (x - area.minX()) * area.depth() + z - area.minZ();
    }

    private int wrapped(int step) {
        return Math.floorMod(step, line.length());
    }

    WallLine line() {
        return line;
    }

    /** Every column the wall may take. */
    LayoutBounds area() {
        return area;
    }

    List<GateSpot> gates() {
        return gates;
    }

    List<TowerSpot> towers() {
        return towers;
    }

    int step(int x, int z) {
        return nearest.step(x, z);
    }

    double out(int x, int z) {
        return nearest.out(x, z);
    }

    /** The number of the tower or gate the step lies in, or {@link WallLevels#CURTAIN}; the gates come after the towers. */
    int span(int step) {
        return spans[wrapped(step)];
    }

    boolean isGate(int step) {
        return span(step) >= towers.size();
    }

    int[] spans() {
        return spans;
    }

    boolean isOpen(int step) {
        return open[wrapped(step)];
    }

    boolean[] open() {
        return open;
    }

    boolean isWet(int step) {
        return wet[wrapped(step)];
    }

    /** Whether the column is part of the wall itself, also where a tower or a gate stands over it. */
    boolean isWall(int x, int z) {
        return isLine(x, z) && !open[nearest.step(x, z)];
    }

    /** What closes the gap of the wall on a column, or null. */
    Plug plug(int x, int z) {
        return isLine(x, z) ? plugs[nearest.step(x, z)] : null;
    }

    /** Whether the wall or one of the towers drawn on it takes the column. */
    boolean isMasonry(int x, int z) {
        return isWall(x, z) || tower(x, z) != null;
    }

    /** The tower drawn on a column, or null. */
    WallTower tower(int x, int z) {
        return area.contains(x, z) ? standing[index(x, z)] : null;
    }

    /** Whether the column is one somebody takes who walks along the middle of the wall. */
    boolean isMiddle(int x, int z) {
        return middleColumns.contains(GroundWorks.key(x, z));
    }

    /** All of those in order. Two that follow one another touch side by side, unless the wall is open between them. */
    List<WallCorner> middle() {
        return middle;
    }

    boolean isInner(int x, int z) {
        for (int[] side : WallDrawing.SIDES) {
            if (!isLine(x + side[0], z + side[1]) && nearest.out(x + side[0], z + side[1]) < 0) {
                return true;
            }
        }
        return false;
    }

    /** The columns right behind the wall at a step, {@code width} rows deep. */
    List<WallCorner> inside(int step, int width) {
        List<WallCorner> columns = new ArrayList<>();
        for (WallCorner column : inner.get(wrapped(step))) {
            if (nearest.out(column.x(), column.z()) > -settings.getThickness() / 2D - width) {
                columns.add(column);
            }
        }
        return columns;
    }

    /** The way the wall runs at a step, onward for a {@code way} of 1 and back for -1. */
    BlockFace straight(int step, int way) {
        int side = line.side(step);
        return WallDrawing.face(-line.outZ(side) * way, line.outX(side) * way);
    }

    /** Whether nothing of the wall but its foot takes the column. */
    boolean isFree(int x, int z) {
        return !area.contains(x, z) || marks[index(x, z)] == FREE || marks[index(x, z)] == BESIDE;
    }

    /** Whether the roof of a tower drawn there reaches over a column that is not beside it. */
    boolean isUnderEaves(int x, int z) {
        for (TowerSpot spot : eaves > 1 ? towers : List.<TowerSpot>of()) {
            if (spot.object() == null && spot.tower().plot().grown(eaves).contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    /** Whether somebody can stand on the column behind the wall: nothing of the wall or of anything else is in the way. */
    boolean isOpenYard(int x, int z, LayoutDraft draft) {
        return isFree(x, z) && !isHeld(x, z) && !draft.isOccupied(x, z) && !terrain.isWater(x, z);
    }

    /** Whether something else has the column. */
    boolean isHeld(int x, int z) {
        return held.isHeld(x, z);
    }

    boolean isMoat(int x, int z) {
        return area.contains(x, z) && marks[index(x, z)] == MOAT;
    }

    /** How far ahead of a gate the first column lies that is free of it and of every moat its road has to cross. */
    int beyond(GateSpot spot) {
        int beyond = spot.front() + 2;
        int width = settings.getMoat() == null ? 0 : BERM + settings.getMoat().getWidth();
        for (int ahead = beyond; ahead <= beyond + width; ahead++) {
            for (int sideways = GateDrawing.first(settings) - 1; sideways <= GateDrawing.last(settings) + 1; sideways++) {
                if (isMoat(spot.gate().columnX(ahead, sideways), spot.gate().columnZ(ahead, sideways))) {
                    beyond = ahead + 1;
                }
            }
        }
        return beyond;
    }

    /** How far the column is from the nearer edge of the moat, in blocks. */
    double moatDepth(int x, int z) {
        return moatDepth[index(x, z)];
    }

    boolean takes(int x, int z) {
        return area.contains(x, z) && marks[index(x, z)] != FREE;
    }
}
