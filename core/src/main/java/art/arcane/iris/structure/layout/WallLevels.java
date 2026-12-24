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
 * How high the walk of a wall is at every step of its line. The walk stays level as long as it can and then steps, rather
 * at a tower than between two, never within one, and by few blocks at a time.
 */
final class WallLevels {
    /** The steps of the walk that lie in no tower and no gate. */
    static final int CURTAIN = -1;
    private static final int EASY_STEP = 3;
    /** The most the walk changes from one step to the next; more is spread over several. */
    private static final int MAX_CHANGE = 12;
    /** The most the battlements rise over the stairs they run beside before they take a step themselves. */
    private static final int LEVEL_TOP = 6;
    /** Fewer steps than this between two towers or gates have no room for stairs. */
    private static final int LEAST_RUN = 3;
    /** Far below everything a wall stands on. */
    private static final int NOWHERE = -(1 << 20);
    private static final double STEP = 14D;
    private static final double RISE = 2D;
    private static final double STEEP = 25D;
    private static final double TOO_LOW = 4D;
    private static final double TOO_TALL = 60D;
    /** For every block somebody outside gets closer to the top of the wall than they should. */
    private static final double OVERLOOKED = 50D;
    /** For every step that stairs lack to the next tower. */
    private static final double CROWDED = 100D;
    private static final double BURIED = 1_000D;

    private final int[] levels;
    private final int[] walks;
    private final int[] tops;
    /** Which way the stairs go up at the steps that have some. */
    private final int[] ways;

    /**
     * @param ground  the highest ground under the wall at every step
     * @param lowest  the lowest the walk may be there
     * @param highest the highest it should be, or the masonry under it looks too tall
     * @param outside the lowest it should be over the land in front of the wall
     * @param stands  the number of the tower or gate each step lies in, or {@link #CURTAIN}
     * @param open    the steps no wall stands at
     * @param height  how high the walk is meant to be over the ground
     */
    WallLevels(int[] ground, int[] lowest, int[] highest, int[] outside, int[] stands, boolean[] open, int height) {
        int[] spans = joined(stands, open);
        levels = settled(ground, lowest, highest, outside, spans, open, height);
        walks = new int[levels.length];
        tops = new int[levels.length];
        ways = new int[levels.length];
        boolean raised = true;
        while (raised) {
            System.arraycopy(levels, 0, walks, 0, levels.length);
            System.arraycopy(levels, 0, tops, 0, levels.length);
            raised = climb(-1, spans, open) || climb(1, spans, open);
        }
        for (int step = 0; step < levels.length; step++) {
            int below = Math.floorMod(step - ways[step], levels.length);
            levels[step] = !open[below] && walks[below] >= walks[step] ? walks[step] : levels[step];
        }
    }

    /**
     * The stretches over which no walk that changes by no more than a block per step gets down from the lowest it may be at one
     * end to the highest it should be at the other.
     */
    static List<Stretch> tooSteep(int[] lowest, int[] highest, int[] stands, boolean[] open) {
        List<Stretch> steep = new ArrayList<>();
        for (int way = -1; way <= 1; way += 2) {
            int least = lowest[0];
            int from = 0;
            for (int walked = 0; walked < 2 * lowest.length; walked++) {
                int step = Math.floorMod(way * walked, lowest.length);
                least -= stands[step] == CURTAIN ? 1 : 0;
                if (lowest[step] >= least || open[Math.floorMod(step - way, lowest.length)]) {
                    least = lowest[step];
                    from = walked;
                }
                if (!open[step] && least > highest[step]) {
                    steep.add(new Stretch(Math.floorMod(way > 0 ? from : -walked, lowest.length), walked - from));
                }
            }
        }
        return steep;
    }

    /** @param length how many steps it goes on after its first */
    record Stretch(int first, int length) {
        boolean contains(int step, int line) {
            return Math.floorMod(step - first, line) <= length;
        }
    }

    /** Counts towers and gates that stand too close to each other for stairs between them as one, so the walk runs level through all of them. */
    private static int[] joined(int[] spans, boolean[] open) {
        int length = spans.length;
        int[] joined = spans.clone();
        for (int step = 0; step < length; step++) {
            if (spans[step] == CURTAIN || spans[(step + 1) % length] == spans[step]) {
                continue;
            }
            int run = 0;
            while (run < LEAST_RUN && spans[(step + 1 + run) % length] == CURTAIN && !open[(step + 1 + run) % length]) {
                run++;
            }
            int other = joined[(step + 1 + run) % length];
            if (run == LEAST_RUN || other == CURTAIN) {
                continue;
            }
            for (int index = 0; index < length; index++) {
                joined[index] = joined[index] == other ? joined[step] : joined[index];
            }
            for (int between = 1; between <= run; between++) {
                joined[(step + between) % length] = joined[step];
            }
        }
        return joined;
    }

    /** The floor of the walk before its stairs. */
    int level(int step) {
        return levels[Math.floorMod(step, levels.length)];
    }

    /** The highest block of the walk, on the stairs between two levels too. */
    int walk(int step) {
        return walks[Math.floorMod(step, walks.length)];
    }

    /** What the battlements stand on. */
    int top(int step) {
        return tops[Math.floorMod(step, tops.length)];
    }

    /** Which way the stairs of the walk go up at a step: 1 onward, -1 back, 0 for a level step. */
    int climbs(int step) {
        return walk(step) == level(step) ? 0 : ways[Math.floorMod(step, ways.length)];
    }

    /**
     * Lays stairs down from every level the walk reaches to the lower ones after it. A doorway is too low to step up in, so a
     * tower or a gate that the stairs do not get down to in time is raised to where they are.
     *
     * @param way which way the stairs go up: 1 onward along the line, -1 back
     * @return whether one was raised, after which all stairs have to be laid again
     */
    private boolean climb(int way, int[] spans, boolean[] open) {
        int length = levels.length;
        int stair = NOWHERE;
        int top = NOWHERE;
        for (int walked = 0; walked < 2 * length; walked++) {
            int step = Math.floorMod(-way * walked, length);
            int before = Math.floorMod(step + way, length);
            if (open[step]) {
                stair = NOWHERE;
                continue;
            }
            if (spans[step] != CURTAIN) {
                if (walked > 0 && !open[before] && walks[before] > levels[step]) {
                    raise(spans, spans[step], walks[before]);
                    return true;
                }
                stair = levels[step];
                top = stair;
                continue;
            }
            if (stair > walks[step]) {
                walks[step] = stair;
                tops[step] = top - (top - stair) / LEVEL_TOP * LEVEL_TOP;
                ways[step] = way;
            }
            if (levels[step] >= stair - 1) {
                stair = levels[step];
                top = stair;
            } else {
                stair--;
            }
        }
        return false;
    }

    private void raise(int[] spans, int span, int level) {
        for (int step = 0; step < levels.length; step++) {
            levels[step] = spans[step] == span ? level : levels[step];
        }
    }

    /** Walks the line twice and keeps the middle, so the end meets the start. */
    private static int[] settled(int[] ground, int[] lowest, int[] highest, int[] outside, int[] spans, boolean[] open, int height) {
        int length = ground.length;
        int bottom = Math.min(Arrays.stream(ground).min().orElse(0), Arrays.stream(lowest).min().orElse(0));
        int most = Math.max(Arrays.stream(lowest).max().orElse(0), Arrays.stream(outside).max().orElse(0));
        int choices = Math.max(Arrays.stream(ground).max().orElse(0) + height, most) + 3 - bottom;
        int offset = 0;
        while (offset < length && spans[offset] == CURTAIN && !open[offset]) {
            offset++;
        }
        int first = offset == length ? 0 : offset;
        while (offset < length && first > -length && spans[Math.floorMod(first - 1, length)] == spans[offset] && spans[offset] != CURTAIN) {
            first--;
        }
        int[] ahead = room(spans, open, 1);
        int[] behind = room(spans, open, -1);
        double[] costs = new double[choices];
        short[][] from = new short[2 * length][choices];
        for (int walked = 0; walked < 2 * length; walked++) {
            int step = Math.floorMod(first + walked - length / 2, length);
            int before = Math.floorMod(step - 1, length);
            boolean free = open[before] || open[step];
            boolean level = !free && spans[step] != CURTAIN && spans[step] == spans[before];
            int cheapest = 0;
            for (int choice = 1; choice < choices; choice++) {
                cheapest = costs[choice] < costs[cheapest] ? choice : cheapest;
            }
            double[] changes = new double[2 * MAX_CHANGE + 1];
            Arrays.setAll(changes, index -> index == MAX_CHANGE || free ? 0
                    : change(index - MAX_CHANGE, spans[before], spans[step], index < MAX_CHANGE ? ahead[step] : behind[before]));
            double[] next = new double[choices];
            Arrays.fill(next, Double.POSITIVE_INFINITY);
            for (int choice = open[step] ? 0 : lowest[step] - bottom; choice < choices; choice++) {
                int earliest = free ? cheapest : level ? choice : Math.max(0, choice - MAX_CHANGE);
                int latest = free ? cheapest : level ? choice : Math.min(choices - 1, choice + MAX_CHANGE);
                double best = walked == 0 ? 0 : Double.POSITIVE_INFINITY;
                for (int earlier = earliest; walked > 0 && earlier <= latest; earlier++) {
                    double cost = costs[earlier] + changes[free ? MAX_CHANGE : choice - earlier + MAX_CHANGE];
                    if (cost < best) {
                        best = cost;
                        from[walked][choice] = (short) earlier;
                    }
                }
                int floor = bottom + choice;
                int above = floor - ground[step] - height;
                next[choice] = best + (open[step] ? 0 : (above < 0 ? -above * TOO_LOW : above) + Math.max(0, floor - highest[step]) * TOO_TALL
                        + Math.max(0, outside[step] - floor) * OVERLOOKED);
            }
            costs = next;
        }
        int choice = 0;
        for (int other = 1; other < choices; other++) {
            choice = costs[other] < costs[choice] ? other : choice;
        }
        int[] levels = new int[length];
        for (int walked = 2 * length - 1; walked >= length / 2; walked--) {
            if (walked < length / 2 + length) {
                levels[Math.floorMod(first + walked - length / 2, length)] = bottom + choice;
            }
            choice = from[walked][choice];
        }
        return levels;
    }

    /** How many steps there are from every one until the next tower or gate, itself included. */
    private static int[] room(int[] spans, boolean[] open, int way) {
        int[] room = new int[spans.length];
        for (int walked = 0; walked < 2 * spans.length; walked++) {
            int step = Math.floorMod(-way * walked, spans.length);
            room[step] = spans[step] != CURTAIN ? 0 : open[step] ? spans.length : Math.min(spans.length, room[Math.floorMod(step + way, spans.length)] + 1);
        }
        return room;
    }

    /**
     * What a change of level costs. A tower or a gate stands at least as high as the walks that lead into it, which have the room for stairs.
     *
     * @param room how many steps the stairs have on the lower side
     */
    private static double change(int rise, int spanBefore, int span, int room) {
        if (rise == 0) {
            return 0;
        }
        int blocks = Math.abs(rise);
        boolean sinks = rise > 0 ? spanBefore != CURTAIN : span != CURTAIN;
        return blocks * RISE + Math.max(0, blocks - EASY_STEP) * STEEP + (span == spanBefore ? STEP : 0) + (sinks ? blocks * BURIED : Math.max(0, blocks + 1 - room) * CROWDED);
    }
}
