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

import art.arcane.iris.structure.placement.PlacedStructurePiece;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

/**
 * Where a wall runs into an object that stands on it. The object seldom fills its plot, and how much of it only shows once it
 * is baked: from the edge of the plot the wall then goes on until it meets the object.
 *
 * @param piece   the tower or gate
 * @param masonry what the wall would have in the plot if the object did not stand there
 * @param outside the columns in and right beside a tower's plot that lie before the wall; none for a gate
 * @param isGate  whether a road leads through the middle of the object
 */
public record WallJoint(PlannedPiece piece, GroundWorks masonry, LongOpenHashSet outside, boolean isGate) {
    /** From this many sides on that something of the object stands on, a block lies within the object. */
    private static final int ENCLOSED = 3;
    /** How far a door may lie back in its wall. */
    private static final int DOORSTEP = 2;
    /** How high over the ground a door can still be entered from there. */
    private static final int DOOR = 3;
    private static final int HEAD = 2;

    /**
     * @param stands the baked object; null when nothing is left of it, which lets the wall run through all of the plot
     * @return the object with the wall in it: without what stood in its way, and with the doors walled up that it would hide or
     * that lead out
     */
    @Nullable
    PlacedStructurePiece close(GroundWorks ground, @Nullable PlacedStructurePiece stands) {
        JoinedObject object = new JoinedObject(stands, piece.plot());
        int level = ground.at(piece.x(), piece.z()).y();
        int walk = level + (int) Math.round(piece.inputs().params().getOrDefault(WallPlanner.RAMPART, 0D));
        LongOpenHashSet closed = reached(open(object, level, walk), ground);
        masonry.forEachRaised((key, runs) -> runs.forEach(run -> raise(GroundWorks.x(key), GroundWorks.z(key), run, closed, ground)));
        object.giveWay(closed);
        object.wallUp((door, side) -> Masonry.y(door) <= walk && closed.contains(JoinedObject.beside(door, side)) || isWayOut(door, side, object, level));
        return object.joined();
    }

    /** What the wall may fill: neither the object itself, nor what lies within it, nor its doorways on the walk. */
    private LongOpenHashSet open(JoinedObject object, int level, int walk) {
        LongOpenHashSet open = new LongOpenHashSet();
        Way way = isGate ? way(object, level) : Way.NONE;
        masonry.forEachRaised((key, runs) -> {
            if (way.contains(piece.sideways(GroundWorks.x(key), GroundWorks.z(key)))) {
                return;
            }
            for (GroundRun run : runs) {
                for (int y = run.from(); y <= run.to(); y++) {
                    long block = Masonry.key(GroundWorks.x(key), y, GroundWorks.z(key));
                    if (!object.isSolid(block) && !(y > walk && object.isKeptClear(block)) && !isWithin(block, object, y <= walk)) {
                        open.add(block);
                    }
                }
            }
        });
        return open;
    }

    /** Whether a tower's door at the height of the ground leads out before the wall, as it can where the wall turns. */
    private boolean isWayOut(long door, int[] side, JoinedObject object, int level) {
        return Masonry.y(door) <= level + DOOR && outside.contains(GroundWorks.key(Masonry.x(door) + side[0], Masonry.z(door) + side[1]))
                && object.distance(door, side) == JoinedObject.NOTHING;
    }

    /** The blocks that go on from what the wall has right outside the plot. */
    private LongOpenHashSet reached(LongOpenHashSet open, GroundWorks ground) {
        LongOpenHashSet reached = new LongOpenHashSet();
        LongArrayFIFOQueue edge = new LongArrayFIFOQueue();
        for (long block : open) {
            for (int[] side : WallDrawing.SIDES) {
                int x = Masonry.x(block) + side[0];
                int z = Masonry.z(block) + side[1];
                if (!piece.plot().contains(x, z) && ground.raised(x, z).stream().anyMatch(run -> run.covers(Masonry.y(block))) && reached.add(block)) {
                    edge.enqueue(block);
                }
            }
        }
        while (!edge.isEmpty()) {
            long block = edge.dequeueLong();
            for (int[] side : WallDrawing.SIDES) {
                reach(JoinedObject.beside(block, side), open, reached, edge);
            }
            reach(block + 1, open, reached, edge);
            reach(block - 1, open, reached, edge);
        }
        return reached;
    }

    private static void reach(long block, LongOpenHashSet open, LongOpenHashSet reached, LongArrayFIFOQueue edge) {
        if (open.contains(block) && reached.add(block)) {
            edge.enqueue(block);
        }
    }

    private static void raise(int x, int z, GroundRun run, LongOpenHashSet closed, GroundWorks ground) {
        int from = run.from();
        for (int y = run.from(); y <= run.to() + 1; y++) {
            if (y > run.to() || !closed.contains(Masonry.key(x, y, z))) {
                if (y > from) {
                    ground.raise(x, z, new GroundRun(from, y - 1, run.blocks(), run.forms(), run.shape(), run.aged()));
                }
                from = y + 1;
            }
        }
    }

    /** @param stepsCount whether the step before a door still belongs to the outside */
    private static boolean isWithin(long block, JoinedObject object, boolean stepsCount) {
        int sides = 0;
        for (int[] side : WallDrawing.SIDES) {
            if (object.distance(block, side) != JoinedObject.NOTHING) {
                sides++;
            } else if (stepsCount && object.distance(block, new int[]{-side[0], -side[1]}) <= DOORSTEP) {
                return false;
            }
        }
        return sides >= ENCLOSED;
    }

    /** The way through a gate, between the innermost blocks that stand to either side of its middle. */
    private Way way(JoinedObject object, int ground) {
        int[] ends = {Integer.MIN_VALUE, Integer.MAX_VALUE};
        object.forEachSolid(block -> {
            int above = Masonry.y(block) - ground;
            if (above >= 1 && above <= HEAD) {
                int sideways = piece.sideways(Masonry.x(block), Masonry.z(block));
                ends[0] = sideways <= 0 ? Math.max(ends[0], sideways) : ends[0];
                ends[1] = sideways >= 0 ? Math.min(ends[1], sideways) : ends[1];
            }
        });
        return ends[0] == Integer.MIN_VALUE || ends[1] == Integer.MAX_VALUE ? Way.NONE : new Way(ends[0], ends[1]);
    }

    /** What lies between two columns to the left and to the right of the middle, without those two. */
    private record Way(int left, int right) {
        private static final Way NONE = new Way(0, 0);

        private boolean contains(int sideways) {
            return sideways > left && sideways < right;
        }
    }
}
