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
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gives the outside of a building its depth: posts, beams and bands in the wall, then everything that stands out from it.
 * What stands out only takes free spots inside the plot, so pieces never cut into each other.
 */
final class FacadeDrawing {
    /** How far porches and balconies reach out from the wall. */
    static final int PLATFORM_DEPTH = 2;
    static final int BARN_LEAF = 2;
    /** How far a balcony reaches out beside its door where the wall is wide enough. */
    private static final int BALCONY_REACH = 2;
    /** The shortest straight side of a round tower that carries a buttress at each end. */
    private static final int SHORTEST_FACE = 5;

    private final BuildingStyle style;
    private final BuildingPlan plan;
    private final BuildingSizes sizes;
    private final WayIn wayIn;
    private final Mason mason;
    private final RNG rng;
    /** The columns right outside a window, by height. */
    private final Map<Integer, Set<Long>> beforeGlass = new HashMap<>();

    FacadeDrawing(BuildingStyle style, BuildingPlan plan, Mason mason, RNG rng) {
        this.style = style;
        this.plan = plan;
        this.sizes = plan.sizes();
        this.wayIn = WayIn.to(plan.door(), sizes);
        this.mason = mason;
        this.rng = rng;
    }

    void draw() {
        boolean braces = style.frame() == BuildingFrame.TIMBER && rng.nextBoolean();
        for (StoreyPlan storey : plan.storeys()) {
            drawFrame(storey, braces);
        }
        for (StoreyPlan storey : plan.storeys()) {
            for (WallOpening opening : List.copyOf(storey.openings())) {
                WallOpening open = opening.isDoor() ? opening : uncovered(storey, opening);
                if (open != null) {
                    cutOpening(storey, open);
                }
            }
        }
        drawEntrance(plan.door());
        for (StoreyPlan storey : plan.storeys()) {
            for (WallOpening opening : storey.openings()) {
                if (!opening.isDoor()) {
                    dressWindow(opening);
                }
            }
        }
        drawColumns();
        if (style.frame() == BuildingFrame.QUOINS || style.frame() == BuildingFrame.PILASTERS || style.frame() == BuildingFrame.COURSES) {
            drawLedges();
        }
        drawJettyBrackets();
        drawSetbacks();
        drawBalcony();
        drawBarnLeaves(plan.door());
        drawSkirt();
        if (style.beamEnds()) {
            drawBeamEnds();
        }
    }

    private boolean isFree(int x, int y, int z) {
        return isOpenAir(x, y, z) && !beforeGlass.getOrDefault(y, Set.of()).contains(column(x, z));
    }

    /** Whether nothing stands at the spot and nobody has to pass there, though it may be before a window. */
    private boolean isOpenAir(int x, int y, int z) {
        return sizes.plot().contains(x, 0, z) && !mason.has(x, y, z) && !isWalled(x, y, z) && !wayIn.needs(x, y, z) && !isBeforeSideDoor(x, y, z);
    }

    /** Whether someone who comes out of a door for a balcony, a flat roof or a court needs the spot. */
    private boolean isBeforeSideDoor(int x, int y, int z) {
        for (StoreyPlan storey : plan.storeys()) {
            if (y <= storey.floorY() || y > storey.floorY() + 2) {
                continue;
            }
            for (WallOpening opening : storey.openings()) {
                for (int position = opening.start(); opening.kind() == WallOpening.Kind.SIDE_DOOR && position <= opening.end(); position++) {
                    if (opening.run().outsideX(position) == x && opening.run().outsideZ(position) == z) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether the spot is inside the building or in one of its walls. */
    private boolean isWalled(int x, int y, int z) {
        for (StoreyPlan storey : plan.storeys()) {
            if (y >= storey.floorY() && y <= storey.ceilingY() && storey.shell().get(x, z) != StoreyPlan.OPEN_AIR) {
                return true;
            }
        }
        return false;
    }

    private void drawFrame(StoreyPlan storey, boolean braces) {
        BuildingFrame frame = style.frame();
        if (frame == BuildingFrame.NONE) {
            return;
        }
        boolean timber = frame == BuildingFrame.TIMBER;
        if (frame == BuildingFrame.QUOINS) {
            drawQuoins(storey);
        }
        boolean hasPosts = timber || frame == BuildingFrame.CORNERS;
        Set<Long> posts = new HashSet<>();
        for (WallRun run : storey.runs()) {
            for (int position = 0; position < run.length(); position++) {
                boolean corner = position == 0 && run.firstCorner() || position == run.length() - 1 && run.lastCorner();
                if (corner && isSquareAt(storey, run.x(position), run.z(position))) {
                    posts.add(column(run.x(position), run.z(position)));
                }
            }
            if (timber) {
                for (int post : run.posts(plan.lines())) {
                    posts.add(column(run.x(post), run.z(post)));
                }
            }
        }
        // Where two wings meet, the wall's inner corner touches no run.
        storey.shell().each((x, z, value) -> {
            if (value == StoreyPlan.WALL && isSquareAt(storey, x, z) && storey.runs().stream().noneMatch(run -> isOn(run, x, z))) {
                posts.add(column(x, z));
            }
        });
        for (WallRun run : storey.runs()) {
            for (int position = 0; position < run.length(); position++) {
                int x = run.x(position);
                int z = run.z(position);
                if (storey.level() == 1 || storey.level() > 0 && frame != BuildingFrame.QUOINS && frame != BuildingFrame.PILASTERS) {
                    band(x, storey.floorY(), z, run, timber);
                }
                StoreyPlan above = storey.level() + 1 < plan.storeys().size() ? plan.storeys().get(storey.level() + 1) : null;
                if (above == null || above.shell().get(x, z) == StoreyPlan.OPEN_AIR) {
                    band(x, storey.ceilingY(), z, run, timber);
                }
            }
        }
        if (hasPosts) {
            storey.shell().each((x, z, value) -> {
                if (posts.contains(column(x, z))) {
                    for (int y = storey.floorY() + (storey.level() > 0 ? 0 : 1); y <= storey.ceilingY(); y++) {
                        if (y < storey.ceilingY() || value == StoreyPlan.WALL) {
                            mason.beam(x, y, z, BuildRole.FRAME, BlockFace.UP);
                        }
                    }
                }
            });
        }
        if (braces && storey.level() > 0 || braces && plan.storeys().size() == 1) {
            drawBraces(storey);
        }
    }

    /** Whether the wall there belongs to a square wing, whose corners can carry posts. */
    private boolean isSquareAt(StoreyPlan storey, int x, int z) {
        for (BuildingWing wing : plan.wingsAt(storey.level())) {
            if (wing.contains(x, z)) {
                return wing.isSquare();
            }
        }
        return false;
    }

    private void drawQuoins(StoreyPlan storey) {
        for (WallRun run : storey.runs()) {
            if (!isSquareAt(storey, run.x(0), run.z(0))) {
                continue;
            }
            for (int y = storey.floorY() + 1; y < storey.ceilingY(); y++) {
                boolean wide = Math.floorMod(y - storey.floorY(), 2) == (run.along() == BlockFace.EAST ? 1 : 0);
                if (run.firstCorner()) {
                    mason.full(run.x(0), y, run.z(0), BuildRole.TRIM);
                    if (wide && run.length() > 4) {
                        mason.full(run.x(1), y, run.z(1), BuildRole.TRIM);
                    }
                }
                int last = run.length() - 1;
                if (run.lastCorner()) {
                    mason.full(run.x(last), y, run.z(last), BuildRole.TRIM);
                    if (wide && run.length() > 4) {
                        mason.full(run.x(last - 1), y, run.z(last - 1), BuildRole.TRIM);
                    }
                }
            }
        }
    }

    /** A ledge over the ground floor, over every second one with courses, and stones under the eaves that seem to carry them. */
    private void drawLedges() {
        List<StoreyPlan> storeys = plan.storeys();
        for (StoreyPlan storey : storeys) {
            StoreyPlan above = storey.level() + 1 < storeys.size() ? storeys.get(storey.level() + 1) : null;
            boolean flat = style.roof().shape() == RoofShape.FLAT;
            boolean plain = storey.level() > 0 && (style.frame() != BuildingFrame.COURSES || storey.level() % 2 == 1);
            for (WallRun run : storey.runs()) {
                for (int position = 0; position < run.length(); position++) {
                    boolean carriesOn = above != null && above.shell().get(run.x(position), run.z(position)) != StoreyPlan.OPEN_AIR;
                    if (carriesOn && plain) {
                        continue;
                    }
                    ledge(run.outsideX(position), run.outsideZ(position), storey.ceilingY(), run.out(), carriesOn, flat);
                    if (position == run.length() - 1 && run.lastCorner() && run.out() != BlockFace.NORTH || position == 0 && run.firstCorner() && run.out() == BlockFace.NORTH) {
                        BlockFace aside = position == 0 ? run.along().opposite() : run.along();
                        ledge(run.outsideX(position) + aside.stepX(), run.outsideZ(position) + aside.stepZ(), storey.ceilingY(), run.out(), carriesOn, flat);
                    }
                }
            }
        }
    }

    private void ledge(int x, int z, int y, BlockFace out, boolean carriesOn, boolean flat) {
        int at = carriesOn || flat || style.roof().overhang() == 0 ? y : y - 1;
        if (!isFree(x, at, z)) {
            return;
        }
        if (carriesOn) {
            mason.slabUnder(x, at, z, BuildRole.TRIM);
        } else {
            mason.stairsUnder(x, at, z, BuildRole.TRIM, out.opposite());
        }
    }

    private void band(int x, int y, int z, WallRun run, boolean timber) {
        if (timber) {
            mason.beam(x, y, z, BuildRole.FRAME, run.along());
        } else {
            mason.full(x, y, z, BuildRole.TRIM);
        }
    }

    private static boolean isOn(WallRun run, int x, int z) {
        int position = run.along() == BlockFace.EAST ? x - run.startX() : z - run.startZ();
        return position >= 0 && position < run.length() && run.x(position) == x && run.z(position) == z;
    }

    /** Stairs under the beam at both ends of a bay, like the knees of a timber frame. */
    private void drawBraces(StoreyPlan storey) {
        int y = storey.ceilingY() - 1;
        for (WallRun run : storey.runs()) {
            for (WallRun.Bay bay : run.bays(plan.lines())) {
                if (bay.width() >= 3) {
                    mason.stairsUnder(run.x(bay.start()), y, run.z(bay.start()), BuildRole.FRAME, run.along().opposite());
                    int end = bay.start() + bay.width() - 1;
                    mason.stairsUnder(run.x(end), y, run.z(end), BuildRole.FRAME, run.along());
                }
            }
        }
    }

    /** The window as low as the eaves or whatever else is before the wall leaves it; null, and closed for good, where nothing is left. */
    private WallOpening uncovered(StoreyPlan storey, WallOpening window) {
        WallRun run = window.run();
        int height = 0;
        while (height < window.height() && isUncovered(run, window, window.bottom() + height)) {
            height++;
        }
        if (height == window.height()) {
            return window;
        }
        storey.close(window);
        if (height == 0) {
            return null;
        }
        WallOpening lower = new WallOpening(window.kind(), run, window.start(), window.width(), window.bottom(), height, window.box());
        storey.open(lower);
        return lower;
    }

    private boolean isUncovered(WallRun run, WallOpening window, int y) {
        for (int position = window.start(); position <= window.end(); position++) {
            if (mason.has(run.outsideX(position), y, run.outsideZ(position))) {
                return false;
            }
        }
        return true;
    }

    private void cutOpening(StoreyPlan storey, WallOpening opening) {
        WallRun run = opening.run();
        boolean arched = opening.width() > 1 && (opening.isDoor() ? style.door().arched() && opening.height() > 2 : style.windows().arched() && opening.height() > 1);
        for (int position = opening.start(); position <= opening.end(); position++) {
            int x = run.x(position);
            int z = run.z(position);
            for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
                boolean top = y == opening.bottom() + opening.height() - 1;
                boolean first = position == opening.start();
                if (arched && top && (first || position == opening.end())) {
                    mason.stairsUnder(x, y, z, BuildRole.TRIM, first ? run.along().opposite() : run.along());
                } else if (opening.isDoor()) {
                    mason.air(x, y, z);
                } else {
                    mason.put(x, y, z, BuildRole.WINDOW, BlockShape.of(BlockForm.PANE));
                    beforeGlass.computeIfAbsent(y, ignored -> new HashSet<>()).add(column(run.outsideX(position), run.outsideZ(position)));
                }
            }
        }
        if (opening.isDoor()) {
            surround(storey, opening);
        } else if (style.windows().surrounds() || style.windows().lintels()) {
            boolean sides = style.windows().surrounds() && !isCrowded(storey, opening);
            // The row below is left out where it would run into the window of the floor below.
            frame(opening, sides, sides && storey.height() - opening.height() > 2);
        }
        if (opening.kind() == WallOpening.Kind.SIDE_DOOR || opening.isDoor() && !style.door().open()) {
            for (int position = opening.start(); position <= opening.end(); position++) {
                boolean hingeRight = opening.width() == 2 && position == opening.start() == (run.along().turned(1) == run.out());
                mason.door(run.x(position), opening.bottom(), run.z(position), BuildRole.DOOR, run.out(), hingeRight);
            }
        }
        for (int position = opening.start(); opening.isDoor() && position <= opening.end(); position++) {
            for (int y = opening.bottom(); y < opening.bottom() + 2; y++) {
                if (sizes.plot().contains(run.outsideX(position), 0, run.outsideZ(position))) {
                    mason.air(run.outsideX(position), y, run.outsideZ(position));
                }
            }
        }
    }

    /** Trim in the wall around a doorway. */
    private void surround(StoreyPlan storey, WallOpening door) {
        WallRun run = door.run();
        BuildRole role = style.frame() == BuildingFrame.TIMBER || style.frame() == BuildingFrame.CORNERS ? BuildRole.FRAME : BuildRole.TRIM;
        int lintelY = door.bottom() + door.height();
        for (int position = door.start() - 1; position <= door.end() + 1; position++) {
            boolean jamb = position < door.start() || position > door.end();
            if (position < 0 || position >= run.length()) {
                continue;
            }
            for (int y = door.bottom(); jamb && y < lintelY; y++) {
                mason.beam(run.x(position), y, run.z(position), role, BlockFace.UP);
            }
            if (lintelY < storey.ceilingY()) {
                mason.beam(run.x(position), lintelY, run.z(position), role, run.along());
            }
        }
    }

    /** Whether another opening in the same wall is so close that the trim of the two would touch. */
    private static boolean isCrowded(StoreyPlan storey, WallOpening window) {
        return storey.openings().stream().anyMatch(other -> other != window && other.run() == window.run()
                && other.start() <= window.end() + 3 && other.end() >= window.start() - 3);
    }

    /** Trim in the wall above a window, and beside and below it when asked for. */
    private void frame(WallOpening window, boolean sides, boolean below) {
        WallRun run = window.run();
        int topY = window.bottom() + window.height();
        for (int position = Math.max(0, window.start() - 1); position <= Math.min(run.length() - 1, window.end() + 1); position++) {
            boolean beside = position < window.start() || position > window.end();
            mason.full(run.x(position), topY, run.z(position), BuildRole.TRIM);
            if (below) {
                mason.full(run.x(position), window.bottom() - 1, run.z(position), BuildRole.TRIM);
            }
            for (int y = window.bottom(); sides && beside && y < topY; y++) {
                mason.full(run.x(position), y, run.z(position), BuildRole.TRIM);
            }
        }
    }

    private void dressWindow(WallOpening window) {
        WallRun run = window.run();
        BuildingWindows windows = style.windows();
        int topY = window.bottom() + window.height() - 1;
        for (int position = window.start(); position <= window.end(); position++) {
            int x = run.outsideX(position);
            int z = run.outsideZ(position);
            if ((windows.sills() || window.box()) && isFree(x, window.bottom() - 1, z)) {
                mason.slabUnder(x, window.bottom() - 1, z, BuildRole.TRIM);
                if (window.box() && isOpenAir(x, window.bottom(), z)) {
                    mason.put(x, window.bottom(), z, BuildRole.PLANTS, BlockShape.FULL);
                }
            }
        }
        if (!sizes.shutters()) {
            return;
        }
        for (int position : new int[]{window.start() - 1, window.end() + 1}) {
            if (position < 0 || position >= run.length() || !isFree(run.outsideX(position), window.bottom(), run.outsideZ(position))) {
                continue;
            }
            for (int y = window.bottom(); y <= topY; y++) {
                if (isFree(run.outsideX(position), y, run.outsideZ(position))) {
                    mason.put(run.outsideX(position), y, run.outsideZ(position), BuildRole.SHUTTER,
                            BlockShape.facing(BlockForm.TRAPDOOR, run.out()).with("open", "true"));
                }
            }
        }
    }

    private void drawEntrance(WallOpening door) {
        WallRun run = door.run();
        int floorY = plan.ground().floorY();
        int raise = sizes.raise();
        BuildingPorch porch = sizes.porch();
        int deck = wayIn.deck();
        int z = run.z(0);
        int from = run.x(door.start()) - 1;
        int to = run.x(door.end()) + 1;
        for (int x = from; x <= to; x++) {
            for (int out = 1; out <= deck; out++) {
                for (int y = 0; y < raise; y++) {
                    if (canStepOn(x, z + out)) {
                        mason.full(x, y, z + out, BuildRole.STEPS);
                    }
                }
            }
            for (int step = 0; step < raise; step++) {
                if (canStepOn(x, z + deck + 1 + step)) {
                    for (int y = 0; y < raise - 1 - step; y++) {
                        mason.full(x, y, z + deck + 1 + step, BuildRole.STEPS);
                    }
                    mason.stairs(x, raise - 1 - step, z + deck + 1 + step, BuildRole.STEPS, BlockFace.NORTH);
                }
            }
        }
        for (int position = door.start(); position <= door.end(); position++) {
            for (int out = 0; out <= deck + raise; out++) {
                mason.spare(run.x(position), floorY - Math.max(0, out - deck - 1), z + out);
            }
            for (int out = 1; out <= Math.max(2, deck + raise + 1); out++) {
                for (int y = Math.max(0, floorY + 1 - Math.max(0, out - deck)); y <= floorY + 3; y++) {
                    if (sizes.plot().contains(run.x(position), 0, z + out) && !mason.has(run.x(position), y, z + out)) {
                        mason.air(run.x(position), y, z + out);
                    }
                }
            }
        }
        mason.site().anchor(ObjectAnchor.ENTRANCE, run.x(door.start() + (door.width() - 1) / 2), 0, wayIn.groundZ(), BlockFace.SOUTH);
        switch (porch) {
            case PORCH -> drawPorch(from, to, z, floorY);
            case CANOPY -> drawCanopy(from, to, z, floorY + door.height() + 1);
            case NONE -> drawDoorLight(door, floorY);
        }
    }

    private boolean canStepOn(int x, int z) {
        return sizes.plot().contains(x, 0, z) && plan.ground().shell().get(x, z) == StoreyPlan.OPEN_AIR;
    }

    private void drawPorch(int from, int to, int z, int floorY) {
        for (int x : new int[]{from, to}) {
            for (int y = floorY + 1; y <= floorY + 2; y++) {
                if (isFree(x, y, z + PLATFORM_DEPTH)) {
                    mason.put(x, y, z + PLATFORM_DEPTH, BuildRole.FENCE, BlockShape.of(BlockForm.FENCE));
                }
            }
            for (int out = 1; out <= PLATFORM_DEPTH; out++) {
                if (isFree(x, floorY + 3, z + out)) {
                    mason.beam(x, floorY + 3, z + out, BuildRole.FRAME, BlockFace.SOUTH);
                }
            }
        }
        for (int x = from + 1; x < to; x++) {
            mason.beam(x, floorY + 3, z + PLATFORM_DEPTH, BuildRole.FRAME, BlockFace.EAST);
        }
        int lightY = style.roofOf(plan.outline().main(), plan.outline()).shape() == RoofShape.FLAT ? coverPorch(from, to, z, floorY + 4) : roofPorch(from, to, z, floorY + 4);
        if (style.door().light()) {
            hang((from + to) / 2, lightY, z + 1);
        }
    }

    /** Lays slabs over the porch of a building with a flat roof. Returns the height right under them. */
    private int coverPorch(int from, int to, int z, int y) {
        for (int x = from - 1; x <= to + 1; x++) {
            for (int out = 1; out <= PLATFORM_DEPTH + 1; out++) {
                if (isFree(x, y, z + out)) {
                    mason.slab(x, y, z + out, BuildRole.ROOF);
                }
            }
        }
        return y - 1;
    }

    /** Builds a gable over the porch. Returns the height right under its ridge. */
    private int roofPorch(int from, int to, int z, int y) {
        RoofDrawing roof = new RoofDrawing(mason, sizes.plot(), new RoofStyle(RoofShape.GABLE, RoofRidge.FRONT_TO_BACK, 1, 1, 0, 0, false));
        boolean room = sizes.plot().maxZ() > z + PLATFORM_DEPTH;
        roof.add(RoofWing.square(from, z + 1, to, z + PLATFORM_DEPTH, y, false, true, !room));
        roof.draw((x, roofY, roofZ) -> isWalled(x, roofY, roofZ));
        roof.closeGables((x, gableZ) -> gableZ == z + PLATFORM_DEPTH && x >= from && x <= to, y, List.of());
        return Math.max(y - 1, roof.undersideY((from + to) / 2, z + 1) - 1);
    }

    private void drawCanopy(int from, int to, int z, int y) {
        for (int x = from; x <= to; x++) {
            if (isFree(x, y, z + 1)) {
                mason.stairs(x, y, z + 1, BuildRole.ROOF, BlockFace.NORTH);
            }
        }
        if (style.door().light()) {
            hang(from, y - 1, z + 1);
        }
    }

    /** A lantern on each side of the door, on an arm that comes out of the wall over it. */
    private void drawDoorLight(WallOpening door, int floorY) {
        if (!style.door().light()) {
            return;
        }
        WallRun run = door.run();
        int y = floorY + 3;
        for (int position : new int[]{door.start() - 1, door.end() + 1}) {
            if (position >= 0 && position < run.length() && isFree(run.outsideX(position), y, run.outsideZ(position))
                    && isFree(run.outsideX(position), y - 1, run.outsideZ(position))) {
                mason.put(run.outsideX(position), y, run.outsideZ(position), BuildRole.FENCE, BlockShape.of(BlockForm.FENCE));
                hang(run.outsideX(position), y - 1, run.outsideZ(position));
            }
        }
    }

    private void hang(int x, int y, int z) {
        if (!mason.has(x, y, z) && mason.has(x, y + 1, z)) {
            mason.put(x, y, z, BuildRole.LIGHT, BlockShape.FULL.with("hanging", "true"));
        }
    }

    /** Pilasters or buttresses in front of the corners and posts, from the ground up. */
    private void drawColumns() {
        BuildingFrame frame = style.frame();
        if (frame != BuildingFrame.PILASTERS && frame != BuildingFrame.BUTTRESSES) {
            return;
        }
        StoreyPlan ground = plan.ground();
        for (WallRun run : ground.runs()) {
            boolean square = isSquareAt(ground, run.x(0), run.z(0));
            if (!plan.outline().joints().isEmpty() && !plan.outline().main().contains(run.x(run.length() / 2), run.z(run.length() / 2)) || !square && run.length() < SHORTEST_FACE) {
                continue;
            }
            List<Integer> positions = new ArrayList<>(square ? run.posts(plan.lines()) : List.of());
            positions.add(0);
            positions.add(run.length() - 1);
            for (int position : positions) {
                int x = run.outsideX(position);
                int z = run.outsideZ(position);
                int topY = frame == BuildingFrame.BUTTRESSES ? buttressTop(run, position) : wallTop(run.x(position), run.z(position)) - 1;
                if (!isFree(x, 0, z) || !isFree(x, ground.floorY() + 1, z) || hidesGlass(x, z, topY)) {
                    continue;
                }
                for (int y = -1; y < topY && isFree(x, y, z); y++) {
                    mason.full(x, y, z, y <= ground.floorY() ? BuildRole.FOUNDATION : BuildRole.TRIM);
                }
                if (isFree(x, topY, z)) {
                    if (frame == BuildingFrame.BUTTRESSES) {
                        mason.stairs(x, topY, z, BuildRole.TRIM, run.out().opposite());
                    } else {
                        mason.full(x, topY, z, BuildRole.TRIM);
                    }
                }
            }
        }
    }

    /** Whether a column up to {@code topY} would stand before a window. */
    private boolean hidesGlass(int x, int z, int topY) {
        return beforeGlass.entrySet().stream().anyMatch(row -> row.getKey() <= topY && row.getValue().contains(column(x, z)));
    }

    /** The height of the last ceiling over a wall block of the ground floor before the wall moves or ends. */
    private int wallTop(int x, int z) {
        int topY = plan.ground().ceilingY();
        for (StoreyPlan storey : plan.storeys()) {
            if (!storey.isWall(x, z)) {
                return topY;
            }
            topY = storey.ceilingY();
        }
        return topY;
    }

    /** Buttresses hold up the ground floor of a house and two thirds of a tower. */
    private int buttressTop(WallRun run, int position) {
        int ceilingY = plan.ground().ceilingY();
        int wallY = wallTop(run.x(position), run.z(position));
        return plan.outline().footprint().onePiece() && plan.outline().main().storeys() > 2 ? Math.max(ceilingY, ceilingY + (wallY - ceilingY) * 2 / 3) - 1 : ceilingY - 1;
    }

    private void drawJettyBrackets() {
        if (sizes.crown() > 0) {
            corbelTop();
        }
        if (sizes.jetty() == 0) {
            return;
        }
        int y = plan.ground().ceilingY() - 1;
        for (WallRun run : plan.ground().runs()) {
            if (run.out() != BlockFace.SOUTH) {
                continue;
            }
            List<Integer> positions = new ArrayList<>(run.posts(plan.lines()));
            positions.add(0);
            positions.add(run.length() - 1);
            for (int position : positions) {
                if (isFree(run.outsideX(position), y, run.outsideZ(position))) {
                    mason.stairsUnder(run.outsideX(position), y, run.outsideZ(position), BuildRole.FRAME, BlockFace.NORTH);
                }
            }
        }
    }

    /** A floor with a railing outside the side door over the front door, on two brackets. */
    private void drawBalcony() {
        if (!sizes.balcony() || plan.storeys().size() < 2) {
            return;
        }
        StoreyPlan storey = plan.storeys().get(1);
        for (WallOpening opening : storey.openings()) {
            WallRun run = opening.run();
            if (opening.kind() != WallOpening.Kind.SIDE_DOOR || run.out() != BlockFace.SOUTH || run.startZ() != plan.door().run().startZ()) {
                continue;
            }
            int z = run.z(0);
            int y = storey.floorY();
            int reach = BALCONY_REACH;
            while (reach > 1 && !hasRoomForBalcony(run, opening, y, reach)) {
                reach--;
            }
            int from = run.x(opening.start()) - reach;
            int to = run.x(opening.end()) + reach;
            for (int x = from; x <= to; x++) {
                for (int out = 1; out <= PLATFORM_DEPTH; out++) {
                    // A ledge along the wall carries the floor's place and the rail on it.
                    if (isFree(x, y, z + out)) {
                        mason.slabUnder(x, y, z + out, BuildRole.FLOOR);
                    }
                    if ((out == PLATFORM_DEPTH || x == from || x == to) && mason.has(x, y, z + out) && isFree(x, y + 1, z + out)) {
                        mason.put(x, y + 1, z + out, BuildRole.FENCE, BlockShape.of(BlockForm.FENCE));
                    }
                }
            }
            for (int x : new int[]{from, to}) {
                if (isFree(x, y - 1, z + 1)) {
                    mason.stairsUnder(x, y - 1, z + 1, BuildRole.FRAME, BlockFace.NORTH);
                }
            }
        }
    }

    /** Whether a balcony can reach this far to both sides of its door and leave some of the wall beside it. */
    private boolean hasRoomForBalcony(WallRun run, WallOpening door, int y, int reach) {
        for (int position = door.start() - reach; position <= door.end() + reach; position++) {
            if (position < 1 || position > run.length() - 2 || !isFree(run.x(position), y, run.z(position) + PLATFORM_DEPTH)) {
                return false;
            }
        }
        return true;
    }

    /** The two leaves of a barn door, slid open along the wall. */
    private void drawBarnLeaves(WallOpening door) {
        if (door.width() <= 2) {
            return;
        }
        WallRun run = door.run();
        for (int offset = 1; offset <= BARN_LEAF; offset++) {
            for (int position : new int[]{door.start() - offset, door.end() + offset}) {
                for (int y = door.bottom(); position >= 0 && position < run.length() && y < door.bottom() + door.height(); y++) {
                    if (isFree(run.outsideX(position), y, run.outsideZ(position))) {
                        mason.put(run.outsideX(position), y, run.outsideZ(position), BuildRole.DOOR, BlockShape.facing(BlockForm.TRAPDOOR, run.out()).with("open", "true"));
                    }
                }
            }
        }
    }

    /** Stones all around under a top floor that reaches out. */
    private void corbelTop() {
        StoreyPlan top = plan.storeys().getLast();
        if (top.level() == 0) {
            return;
        }
        StoreyPlan below = plan.storeys().get(top.level() - 1);
        int y = top.floorY() - 1;
        for (WallRun run : below.runs()) {
            for (int position = 0; position < run.length(); position++) {
                if (isFree(run.outsideX(position), y, run.outsideZ(position))) {
                    mason.stairsUnder(run.outsideX(position), y, run.outsideZ(position), BuildRole.TRIM, run.out().opposite());
                }
            }
        }
    }

    /** Sloped stones on the ledge a floor leaves when the one above it steps in. */
    private void drawSetbacks() {
        for (int level = 1; sizes.taper() > 0 && level < plan.storeys().size(); level++) {
            StoreyPlan storey = plan.storeys().get(level);
            StoreyPlan below = plan.storeys().get(level - 1);
            int y = storey.floorY() + 1;
            for (WallRun run : below.runs()) {
                for (int position = 0; position < run.length(); position++) {
                    int x = run.x(position);
                    int z = run.z(position);
                    if (storey.shell().get(x, z) == StoreyPlan.OPEN_AIR && storey.isWall(run.insideX(position), run.insideZ(position)) && isFree(x, y, z)) {
                        mason.stairs(x, y, z, BuildRole.TRIM, run.out().opposite());
                    }
                }
            }
        }
    }

    /** A sloped foot around a raised foundation. */
    private void drawSkirt() {
        if (sizes.raise() == 0) {
            return;
        }
        for (WallRun run : plan.ground().runs()) {
            for (int position = 0; position < run.length(); position++) {
                if (isFree(run.outsideX(position), 0, run.outsideZ(position))) {
                    mason.stairs(run.outsideX(position), 0, run.outsideZ(position), BuildRole.FOUNDATION, run.out().opposite());
                }
            }
        }
    }

    private void drawBeamEnds() {
        for (StoreyPlan storey : plan.storeys()) {
            int y = storey.ceilingY() - (style.roof().shape() == RoofShape.FLAT ? 1 : 0);
            StoreyPlan above = storey.level() + 1 < plan.storeys().size() ? plan.storeys().get(storey.level() + 1) : null;
            for (WallRun run : storey.runs()) {
                if (run.along() != BlockFace.EAST || above != null && above.shell().get(run.x(run.length() / 2), run.z(run.length() / 2)) != StoreyPlan.OPEN_AIR) {
                    continue;
                }
                for (int position = run.length() % 2 == 0 ? 0 : 1; position < run.length(); position += 2) {
                    if (isFree(run.outsideX(position), y, run.outsideZ(position))) {
                        mason.beam(run.outsideX(position), y, run.outsideZ(position), BuildRole.FRAME, BlockFace.SOUTH);
                    }
                }
            }
        }
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
