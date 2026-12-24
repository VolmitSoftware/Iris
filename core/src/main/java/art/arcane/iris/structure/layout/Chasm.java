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
import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

/**
 * A cleft in the rock that a corridor crosses on a bridge. Its positions are given by how far {@code along} the corridor
 * they are, {@code aside} of its middle line to the east or south, and {@code up} from its floor.
 */
final class Chasm {
    /** A corridor has to run straight and level for this long to come out on one. */
    static final int LEAST_RUN = 14;
    /** Rock left between the cleft and the ends of the straight stretch. */
    private static final int ENDS = 2;
    /** How far the ledge before and behind the bridge reaches. */
    static final int LEDGE = 2;
    private static final int LEAST_LENGTH = 9;
    private static final int LENGTHS = 7;
    private static final int LEAST_HALF = 7;
    private static final int HALVES = 5;
    private static final int LEAST_DEPTH = 6;
    private static final int SHALLOW = 9;
    private static final int DEPTHS = 7;
    private static final int LEAST_RISE = 3;
    private static final int RISES = 4;
    /** How much of a pool stands at the bottom. */
    private static final int POOL = 2;
    private static final int UNEVEN = 3;

    private final Step start;
    private final BlockFace ahead;
    private final Spread spread;
    private final int first;
    private final int length;
    private final int half;
    private final int depth;
    private final int ceiling;
    private final int height;
    private final long seed;

    private Chasm(Step start, int first, int length, CorridorKind corridor, int depth, RNG rng) {
        this.start = start;
        this.ahead = start.ahead();
        this.spread = corridor.spread();
        this.first = first;
        this.length = length;
        this.depth = depth;
        this.height = corridor.height();
        this.half = LEAST_HALF + spread.high() + rng.nextInt(HALVES);
        this.ceiling = height + LEAST_RISE + rng.nextInt(RISES);
        this.seed = rng.nextLong();
    }

    /**
     * Null where the corridor never runs straight for long enough, or the ground under it is not deep enough.
     *
     * @param lowest the lowest floor there may be
     */
    static Chasm under(List<Step> steps, CorridorKind corridor, int lowest, RNG rng) {
        int from = 0;
        int longest = 0;
        int first = 0;
        for (int index = 1; index <= steps.size(); index++) {
            Step before = steps.get(index - 1);
            Step step = index < steps.size() ? steps.get(index) : null;
            boolean goesOn = step != null && step.x() == before.x() + before.ahead().stepX() && step.z() == before.z() + before.ahead().stepZ()
                    && step.ahead() == before.ahead() && !step.stair() && !before.stair();
            if (goesOn) {
                continue;
            }
            if (index - first > longest) {
                longest = index - first;
                from = first;
            }
            first = index;
        }
        int depth = Math.min(SHALLOW + rng.nextInt(DEPTHS), steps.get(from).floor() - lowest);
        if (longest < LEAST_RUN || depth < LEAST_DEPTH) {
            return null;
        }
        int length = Math.min(longest - 2 * ENDS - 1, LEAST_LENGTH + rng.nextInt(LENGTHS));
        int start = from + (longest - length + 1) / 2;
        return new Chasm(steps.get(start), start, length, corridor, depth, rng);
    }

    /** Whether the corridor is out in the open at a step. */
    boolean isAt(int index) {
        return index >= first && index < first + length;
    }

    /** Everything it takes, with the rock around it. */
    LayoutBox box() {
        LayoutBounds one = new LayoutBounds(x(-1, -half - 1), z(-1, -half - 1), x(-1, -half - 1), z(-1, -half - 1));
        LayoutBounds other = new LayoutBounds(x(length, half + 1), z(length, half + 1), x(length, half + 1), z(length, half + 1));
        return new LayoutBox(one.union(other), floor() - depth, floor() + ceiling + 2);
    }

    boolean contains(int x, int y, int z) {
        LayoutBox box = box();
        return box.columns().contains(x, z) && y >= box.minY() && y <= box.maxY();
    }

    int x(int along, int aside) {
        return start.x() + along * ahead.stepX() + (ahead.stepX() == 0 ? aside : 0);
    }

    int z(int along, int aside) {
        return start.z() + along * ahead.stepZ() + (ahead.stepX() == 0 ? 0 : aside);
    }

    int floor() {
        return start.floor();
    }

    BlockFace ahead() {
        return ahead;
    }

    int length() {
        return length;
    }

    int depth() {
        return depth;
    }

    /** How far the bridge reaches to the west or north, rail included. */
    int least() {
        return -spread.low() - 1;
    }

    /** How far the bridge reaches to the east or south, rail included; the ladder is right beside it. */
    int most() {
        return spread.high() + 1;
    }

    /** Whether the bridge goes over the pit here, not over a ledge. */
    boolean isBridge(int along) {
        return along >= LEDGE && along < length - LEDGE;
    }

    boolean isPool(int up) {
        return up <= POOL - depth;
    }

    /** Every open position, the bridge left out. */
    void open(Cell visitor) {
        for (int aside = -half; aside <= half; aside++) {
            for (int up = 1 - depth; up <= ceiling + 1; up++) {
                int narrower = narrower(aside, up);
                for (int along = 0; along < length; along++) {
                    if (isOpen(along, aside, up, narrower)) {
                        visitor.at(along, aside, up);
                    }
                }
            }
        }
    }

    private boolean isOpen(int along, int aside, int up, int narrower) {
        boolean onLedge = aside >= least() - 1 && aside <= most() + 1;
        if (up > 0 && onLedge && up <= height) {
            return true;
        }
        if (up > top(along, aside)) {
            return false;
        }
        if (up > 0 && onLedge) {
            return true;
        }
        if (!isBridge(along) || up == 0 && aside >= least() && aside <= most()) {
            return false;
        }
        return along >= LEDGE + narrower && along < length - LEDGE - narrower;
    }

    /** How many rows less the cleft takes at each end, so it closes to both sides and further down. */
    private int narrower(int aside, int up) {
        int rows = length - 2 * LEDGE;
        double off = Math.max(0, Math.abs(aside) - most() - 1) / (double) (half - most() - 1);
        if (off == 0) {
            return 0;
        }
        double uneven = PartNoise.patches(aside, up, 0, UNEVEN, seed) - 0.4D;
        double deeper = up < 0 ? -up / (double) depth : 0;
        return Math.clamp(Math.round(off * off * rows / 2 + (1 + deeper) * uneven), 0, (rows - 1) / 2);
    }

    private double top(int along, int aside) {
        double off = Math.abs(aside) / (half + 1D);
        double end = Math.abs(2 * along - length + 1) / (length + 1D);
        return (ceiling + 1) * (1 - Math.pow(off, 2.4D)) * (1 - 0.35D * end * end) + 2 * (PartNoise.patches(along, 7, aside, UNEVEN, seed) - 0.5D);
    }

    interface Cell {
        void at(int along, int aside, int up);
    }
}
