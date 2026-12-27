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
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What stands where in a plan, for tests that walk through it and check that it holds together. Objects are solid boxes. */
final class BuiltPlan {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int HEADROOM = 2;

    private final LayoutPlan plan;
    private final LayoutTerrain land;

    BuiltPlan(LayoutPlan plan, LayoutTerrain land) {
        this.plan = plan;
        this.land = land;
    }

    int ground(int x, int z) {
        GroundColumn column = plan.ground().at(x, z);
        return column == null ? land.ground(x, z) : column.y();
    }

    boolean isRaised(int x, int y, int z) {
        for (GroundRun run : plan.ground().raised(x, z)) {
            if (run.covers(y)) {
                return true;
            }
        }
        return false;
    }

    private GroundRun run(int x, int y, int z) {
        GroundRun last = null;
        for (GroundRun run : plan.ground().raised(x, z)) {
            last = run.covers(y) ? run : last;
        }
        return last;
    }

    /** The most masonry to be seen in one piece on either side of a wall, from the ground up to the floor of its walk. */
    int tallestFace(String floor) {
        int[] tallest = {0};
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            int walk = walk(x, z, floor);
            for (int[] side : SIDES) {
                boolean seen = !isMasonry(x + side[0], z + side[1], walk) && !land.isWater(x + side[0], z + side[1]);
                if (walk > Integer.MIN_VALUE && isMasonry(x, z, walk) && seen) {
                    tallest[0] = Math.max(tallest[0], walk - Math.min(ground(x, z), ground(x + side[0], z + side[1])));
                }
            }
        });
        return tallest[0];
    }

    /** Whether a wall stands on the column, not only its foot or its battlements. */
    private boolean isMasonry(int x, int z, int walk) {
        return isRaised(x, Math.floorDiv(ground(x, z) + walk, 2), z);
    }

    /** The lowest floor over the nearest column that has one. */
    private int walk(int x, int z, String floor) {
        for (int around = 0; around <= 2; around++) {
            int lowest = Integer.MAX_VALUE;
            for (int besideX = x - around; besideX <= x + around; besideX++) {
                for (int besideZ = z - around; besideZ <= z + around; besideZ++) {
                    for (GroundRun run : plan.ground().raised(besideX, besideZ)) {
                        lowest = run.blocks().getPalette().getFirst().getBlock().equals(floor) ? Math.min(lowest, run.to()) : lowest;
                    }
                }
            }
            if (lowest < Integer.MAX_VALUE) {
                return lowest;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isWater(GroundRun run) {
        return run != null && run.blocks().getPalette().getFirst().getBlock().contains("water");
    }

    boolean isSolid(int x, int y, int z) {
        GroundRun run = run(x, y, z);
        return y <= ground(x, z) || run != null && !isWater(run);
    }

    boolean isWet(int x, int y, int z) {
        return isWater(run(x, y, z)) || !isSolid(x, y, z) && land.isWater(x, z) && y <= land.waterSurface(x, z);
    }

    /** The highest block of the column. */
    int top(int x, int z) {
        int top = ground(x, z);
        for (GroundRun run : plan.ground().raised(x, z)) {
            top = Math.max(top, run.to());
        }
        return top;
    }

    /**
     * Whether somebody on foot gets from the ground of one column to that of another, one block up or down at a time.
     *
     * @param shut columns nobody passes
     */
    boolean leads(WallCorner from, WallCorner to, LayoutBounds within, LongOpenHashSet shut) {
        return reached(from, within, shut).contains(place(to.x(), ground(to.x(), to.z()), to.z()));
    }

    LongOpenHashSet reached(WallCorner from, LayoutBounds within, LongOpenHashSet shut) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        long start = place(from.x(), ground(from.x(), from.z()), from.z());
        seen.add(start);
        next.enqueue(start);
        while (!next.isEmpty()) {
            long at = next.dequeueLong();
            int x = (int) (at >> 38);
            int z = (int) (at << 26 >> 38);
            int y = (int) (at & 0xFFF) - 2_048;
            climb(x, isLadder(x, y + 1, z) ? y + 1 : y, z, seen, next);
            for (int[] side : SIDES) {
                int besideX = x + side[0];
                int besideZ = z + side[1];
                if (!within.contains(besideX, besideZ) || shut.contains(GroundWorks.key(besideX, besideZ)) || isCovered(besideX, besideZ)) {
                    continue;
                }
                for (int step = 1; step >= -1; step--) {
                    if (stands(besideX, y + step, besideZ) && (step < 1 || !isSolid(x, y + HEADROOM + 1, z) || isLadder(x, y + HEADROOM + 1, z))
                            && (step > -1 || !isSolid(besideX, y + HEADROOM, besideZ)) && seen.add(place(besideX, y + step, besideZ))) {
                        next.enqueue(place(besideX, y + step, besideZ));
                        break;
                    }
                }
            }
        }
        return seen;
    }

    /**
     * The columns somebody gets to who climbs one block at a time but falls any distance.
     *
     * @param shut columns nobody passes
     */
    LongOpenHashSet falls(WallCorner from, LayoutBounds within, LongOpenHashSet shut) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        seen.add(GroundWorks.key(from.x(), from.z()));
        next.enqueue(GroundWorks.key(from.x(), from.z()));
        while (!next.isEmpty()) {
            long at = next.dequeueLong();
            for (int[] side : SIDES) {
                int x = GroundWorks.x(at) + side[0];
                int z = GroundWorks.z(at) + side[1];
                long key = GroundWorks.key(x, z);
                if (within.contains(x, z) && !shut.contains(key) && !isCovered(x, z) && foot(x, z) <= foot(GroundWorks.x(at), GroundWorks.z(at)) + 1 && seen.add(key)) {
                    next.enqueue(key);
                }
            }
        }
        return seen;
    }

    private int foot(int x, int z) {
        return stands(x, ground(x, z), z) ? ground(x, z) : top(x, z);
    }

    /** Adds everywhere one can step off the ladder that is there. */
    private void climb(int x, int y, int z, LongOpenHashSet seen, LongArrayFIFOQueue next) {
        if (!isLadder(x, y, z)) {
            return;
        }
        int lowest = y;
        int highest = y;
        while (isLadder(x, lowest - 1, z)) {
            lowest--;
        }
        while (isLadder(x, highest + 1, z)) {
            highest++;
        }
        for (int feet = lowest; feet <= highest + 1; feet++) {
            for (int[] side : SIDES) {
                if (stands(x + side[0], feet - 1, z + side[1]) && seen.add(place(x + side[0], feet - 1, z + side[1]))) {
                    next.enqueue(place(x + side[0], feet - 1, z + side[1]));
                }
            }
        }
    }

    private boolean isLadder(int x, int y, int z) {
        GroundRun run = run(x, y, z);
        return run != null && run.blocks().getPalette().getFirst().getBlock().contains("ladder");
    }

    /** Every floor of a block that one could stand on and that is not among the places somebody gets to. */
    List<String> unreached(LongOpenHashSet reached, String floor) {
        List<String> unreached = new ArrayList<>();
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                if (run.blocks().getPalette().getFirst().getBlock().equals(floor) && stands(x, run.to(), z) && !reached.contains(place(x, run.to(), z))) {
                    unreached.add(x + "," + run.to() + "," + z);
                }
            }
        });
        return unreached;
    }

    /** The columns beside floor somebody gets to where nothing keeps them from falling past the floor. */
    List<WallCorner> drops(LongOpenHashSet reached, String floor) {
        List<WallCorner> drops = new ArrayList<>();
        LongOpenHashSet floors = new LongOpenHashSet();
        plan.ground().forEachRaised((key, runs) -> runs.forEach(run -> {
            if (run.blocks().getPalette().getFirst().getBlock().equals(floor)) {
                floors.add(key);
            }
        }));
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                if (!run.blocks().getPalette().getFirst().getBlock().equals(floor) || !reached.contains(place(x, run.to(), z))) {
                    continue;
                }
                for (int[] side : SIDES) {
                    int y = run.to();
                    boolean open = !isSolid(x + side[0], y + 1, z + side[1]) && !isSolid(x + side[0], y, z + side[1]) && !isSolid(x + side[0], y - 1, z + side[1]);
                    if (open && !floors.contains(GroundWorks.key(x + side[0], z + side[1]))) {
                        drops.add(new WallCorner(x + side[0], z + side[1]));
                    }
                }
            }
        });
        return drops;
    }

    private boolean isCovered(int x, int z) {
        for (PlannedPiece piece : plan.pieces()) {
            if (piece.plot().contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    private boolean stands(int x, int y, int z) {
        if (!isSolid(x, y, z) || isWet(x, y + 1, z)) {
            return false;
        }
        for (int above = 1; above <= HEADROOM; above++) {
            if (isSolid(x, y + above, z) && !isLadder(x, y + above, z)) {
                return false;
            }
        }
        return true;
    }

    static long place(int x, int y, int z) {
        return (long) x << 38 | (z & 0x3FFFFFFL) << 12 | y + 2_048;
    }

    /** Every rung with nothing solid behind it. */
    List<String> looseRungs() {
        List<String> loose = new ArrayList<>();
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                for (int y = run.from(); y <= run.to(); y++) {
                    if (!isLadder(x, y, z) || run(x, y, z) != run) {
                        continue;
                    }
                    BlockFace behind = run.shape().facing().opposite();
                    if (!isSolid(x + behind.stepX(), y, z + behind.stepZ()) || isLadder(x + behind.stepX(), y, z + behind.stepZ())) {
                        loose.add(x + "," + y + "," + z);
                    }
                }
            }
        });
        return loose;
    }

    /** Every raised block that is not joined to the ground, side by side or one on another. */
    List<String> floating() {
        LongOpenHashSet blocks = new LongOpenHashSet();
        LongOpenHashSet held = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                for (int y = run.from(); y <= run.to(); y++) {
                    long place = place(x, y, z);
                    blocks.add(place);
                    if (y <= ground(x, z) + 1 && held.add(place)) {
                        next.enqueue(place);
                    }
                }
            }
        });
        while (!next.isEmpty()) {
            long at = next.dequeueLong();
            int x = (int) (at >> 38);
            int z = (int) (at << 26 >> 38);
            int y = (int) (at & 0xFFF) - 2_048;
            for (long beside : new long[]{place(x + 1, y, z), place(x - 1, y, z), place(x, y, z + 1), place(x, y, z - 1), at + 1, at - 1}) {
                if (blocks.contains(beside) && held.add(beside)) {
                    next.enqueue(beside);
                }
            }
        }
        List<String> floating = new ArrayList<>();
        blocks.forEach((long block) -> {
            if (!held.contains(block)) {
                floating.add((block >> 38) + "," + ((block & 0xFFF) - 2_048) + "," + (block << 26 >> 38));
            }
        });
        return floating;
    }

    /** Water the plan pours that could run out sideways or down. */
    List<String> leaks() {
        List<String> leaks = new ArrayList<>();
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (GroundRun run : runs) {
                for (int y = run.from(); isWater(run) && y <= run.to(); y++) {
                    for (int[] side : SIDES) {
                        if (!isSolid(x + side[0], y, z + side[1]) && !isWet(x + side[0], y, z + side[1])) {
                            leaks.add(x + "," + y + "," + z);
                        }
                    }
                }
            }
        });
        return leaks;
    }

    static String described(LayoutPlan plan) {
        if (plan == null) {
            return "none";
        }
        List<String> lines = new ArrayList<>();
        plan.pieces().forEach(piece -> lines.add(described(piece)));
        plan.ground().forEach((key, column) -> lines.add(key + " " + column.y() + " " + column.kind() + " " + column.headroom()
                + " " + (column.surface().top() == null) + (column.fence() == null)));
        plan.ground().forEachRaised((key, runs) -> runs.forEach(run -> lines.add(key + " " + run.from() + ".." + run.to() + run.shape()
                + run.blocks().getPalette())));
        lines.sort(null);
        return String.join("\n", lines);
    }

    /** Lists the width before the depth. A copied map swaps them in every other run of Java. */
    private static String described(PlannedPiece piece) {
        Map<String, Double> params = piece.inputs().params();
        Map<String, Double> ordered = new TreeMap<>(Comparator.reverseOrder());
        ordered.putAll(params);
        return piece.toString().replace(params.toString(), ordered.toString());
    }

    /** A short name for what {@link #described} says but for the addresses of objects, to write down which plan a seed has. */
    static String digest(LayoutPlan plan) {
        return String.format("%08x", described(plan).replaceAll("@[0-9a-f]+", "").hashCode());
    }
}
