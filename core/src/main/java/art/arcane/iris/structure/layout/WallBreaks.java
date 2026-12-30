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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where a ruined wall has come down. Long stretches stand, others are gone to the ground, and between the two it falls in
 * broad steps. A tower loses one side.
 */
final class WallBreaks implements WallRuin.Standing {
    /** How many steps of the wall fall together. */
    private static final int LUMP = 3;
    /** Between how many steps the wall goes from standing to fallen and back. */
    private static final int PATCH = 15;
    /** How much of the wear it takes from the first block that falls to a gap. */
    private static final double FALL = 0.26D;
    private static final double SPREAD = 1.12D;
    private static final double TOWER_SPREAD = 1.5D;
    /** How far across a tower its broken side slopes, in radii. */
    private static final double TOWER_SLOPE = 1.1D;
    private static final double TOWER_LOSS = 0.85D;
    private static final int COURSE = 2;
    /** A tower that lost more than this has neither roof nor battlements. */
    private static final double BARE = 0.08D;
    /** How far below its uppermost floor nothing sticks out of such a tower any more. */
    private static final int EAVES = 3;
    private static final double CHIPPED = 0.25D;

    private final WallDrawing wall;
    private final WallTrace trace;
    private final WallLevels levels;
    private final LayoutNoise noise;
    private final double decay;
    /** How many blocks every lump of the line has lost. */
    private final int[] lost;
    private final List<BrokenTower> towers = new ArrayList<>();

    WallBreaks(WallDrawing wall, WallTrace trace, WallLevels levels, LayoutNoise noise, double decay) {
        this.wall = wall;
        this.trace = trace;
        this.levels = levels;
        this.noise = noise;
        this.decay = decay;
        this.lost = losses();
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (spot.object() == null) {
                breakTower(spot.tower(), levels.level(spot.step()) + TowerDrawing.rise(wall.settings, spot.tower()));
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            for (WallTower flank : spot.object() == null ? GateDrawing.flanks(wall.settings, spot.gate()) : new WallTower[0]) {
                breakTower(flank, levels.level(spot.step()) + TowerDrawing.rise(wall.settings, flank));
            }
        }
    }

    /**
     * A tower that breaks across a slanting plane.
     *
     * @param crown the height of its uppermost floor
     * @param share how much of it is gone, from 0 to 1
     */
    private record BrokenTower(WallTower tower, int ground, int crown, double share, double toX, double toZ) {
    }

    private int[] losses() {
        WallLine line = trace.line();
        int lumps = Math.max(4, line.length() / LUMP);
        int patches = Math.max(3, Math.round((float) line.length() / PATCH));
        int[] stands = new int[lumps];
        for (int lump = 0; lump < lumps; lump++) {
            double at = (double) lump * patches / lumps;
            int patch = (int) at;
            double eased = (at - patch) * (at - patch) * (3 - 2 * (at - patch));
            double before = noise.grain(patch, 7_919);
            double worn = before + (noise.grain((patch + 1) % patches, 7_919) - before) * eased;
            stands[lump] = -(int) Math.round(Math.clamp((decay * SPREAD - worn) / FALL, 0, 1) * height(lump * line.length() / lumps));
        }
        int[] even = widest(widest(widest(widest(stands, -1, 1), 1, -1), 1, 1), -1, -1);
        return Arrays.stream(even).map(left -> -left).toArray();
    }

    /** How high the wall stood at a step before anything fell. */
    private int height(int step) {
        return Math.max(0, levels.top(step) - wall.draft.ground(trace.line().x(step), trace.line().z(step)));
    }

    /** Whether the wall has come down to the ground anywhere, which makes a ruin of it. */
    boolean isTorn() {
        for (int lump = 0; lump < lost.length; lump++) {
            int step = lump * trace.line().length() / lost.length;
            if (lost[lump] > 0 && lost[lump] >= height(step) && !trace.isOpen(step)) {
                return true;
            }
        }
        return false;
    }

    /** The lowest (-1) or highest (1) of every lump and the one beside it, which takes out pieces only one lump wide. */
    private static int[] widest(int[] lumps, int highest, int beside) {
        int[] wider = new int[lumps.length];
        for (int lump = 0; lump < lumps.length; lump++) {
            int other = lumps[Math.floorMod(lump + beside, lumps.length)];
            wider[lump] = highest > 0 ? Math.max(lumps[lump], other) : Math.min(lumps[lump], other);
        }
        return wider;
    }

    private void breakTower(WallTower tower, int crown) {
        double angle = noise.grain(tower.x() + 31, tower.z() - 57) * 2 * Math.PI;
        double share = Math.clamp(decay * TOWER_SPREAD - noise.grain(tower.x(), tower.z()), 0, 1);
        towers.add(new BrokenTower(tower, wall.draft.ground(tower.x(), tower.z()), crown, share, Math.cos(angle), Math.sin(angle)));
    }

    @Override
    public int left(int x, int z, int highest) {
        for (BrokenTower broken : towers) {
            if (broken.tower().contains(x, z) || broken.tower().isBeside(x, z)) {
                return left(broken, x, z, highest);
            }
        }
        int step = trace.step(x, z);
        for (WallTrace.GateSpot spot : trace.gates()) {
            if (spot.object() == null && trace.span(step) == trace.span(spot.step())) {
                step = spot.step();
            }
        }
        int gone = lost[Math.min(lost.length - 1, step * lost.length / trace.line().length())];
        if (gone == 0) {
            return highest;
        }
        return Math.min(highest, levels.top(step) - gone - (noise.grain(Math.floorDiv(x, 2), Math.floorDiv(z, 2)) < CHIPPED ? 1 : 0));
    }

    private int left(BrokenTower broken, int x, int z, int highest) {
        WallTower tower = broken.tower();
        double aside = ((Math.floorDiv(x - tower.x(), 2) * 2 + 0.5D) * broken.toX() + (Math.floorDiv(z - tower.z(), 2) * 2 + 0.5D) * broken.toZ()) / (tower.radius() + 1);
        double gone = Math.clamp((aside - 1 + (2 + TOWER_SLOPE) * broken.share()) / TOWER_SLOPE, 0, 1);
        int courses = (int) Math.round(gone * TOWER_LOSS * (broken.crown() - broken.ground()) / COURSE);
        if (courses == 0 && broken.share() <= BARE) {
            return highest;
        }
        int eaves = tower.contains(x, z) ? 0 : EAVES;
        return Math.min(highest, broken.crown() - Math.max(courses * COURSE, eaves));
    }
}
