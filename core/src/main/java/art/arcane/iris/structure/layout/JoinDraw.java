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
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

/** Finds hand-built objects that go on where a door ends, by weight, zone and how many of each may stand. */
final class JoinDraw {
    private final List<Entry> entries = new ArrayList<>();
    /** The entries in the order the draw at hand tries them. A large site draws tens of thousands of times. */
    private final Entry[] order;
    private final Entry[] rest;

    /** Objects without listed doors are left out. */
    JoinDraw(List<IrisLayoutPiece> pieces, PieceCatalog catalog) {
        this(pieces, catalog, true);
    }

    private JoinDraw(List<IrisLayoutPiece> pieces, PieceCatalog catalog, boolean needDoors) {
        for (IrisLayoutPiece piece : pieces) {
            List<Shape> shapes = new ArrayList<>();
            for (String key : piece.getPlace()) {
                PieceCatalog.PieceSize size = catalog.size(key);
                List<PieceDoor> doors = size == null ? List.of() : catalog.doors(key);
                if (!doors.isEmpty() || size != null && !needDoors && !ProceduralObjectCatalog.isProceduralKey(key)) {
                    shapes.add(new Shape(new PieceDraw.Option(key, size, piece), doors));
                }
            }
            if (!shapes.isEmpty()) {
                entries.add(new Entry(piece, shapes.toArray(Shape[]::new)));
            }
        }
        this.order = new Entry[entries.size()];
        this.rest = new Entry[entries.size()];
    }

    /** The starts of an assembly. They only need doors when something is to go on from them. */
    static JoinDraw starts(IrisAssemblyLayout layout, PieceCatalog catalog) {
        return new JoinDraw(layout.getStart(), catalog, !layout.getPieces().isEmpty());
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    /** How many pieces are missing until every entry has its minimum. */
    int missing() {
        int missing = 0;
        for (Entry entry : entries) {
            missing += Math.max(0, entry.piece.getMin() - entry.placed);
        }
        return missing;
    }

    /** One door of every kind and size there is. */
    List<PieceDoor> openings() {
        List<PieceDoor> openings = new ArrayList<>();
        for (Entry entry : entries) {
            for (Shape shape : entry.shapes) {
                for (PieceDoor door : shape.doors) {
                    if (openings.stream().noneMatch(door::isLike)) {
                        openings.add(door);
                    }
                }
            }
        }
        return openings;
    }

    /** No longer counts a piece that was not used after all. */
    void takeBack(Joined joined) {
        entries.stream().filter(entry -> entry.piece == joined.piece.option().entry()).forEach(entry -> entry.placed--);
    }

    /** One object by weight, wherever it goes. */
    Shape any(RNG rng) {
        if (entries.isEmpty()) {
            return null;
        }
        entries.toArray(order);
        sort(0, order.length, rng);
        return order[0].shuffled(rng)[0];
    }

    /**
     * Joins the first object that fits to a door and counts it.
     *
     * @param zone     how far into the site it stands, from the start (0) to the end (1)
     * @param required whether only entries that miss some of their minimum may be taken
     * @param at       where it goes on from
     * @param rule     what else has to hold
     * @return null when nothing fits
     */
    Joined join(RNG rng, double zone, boolean required, Exit at, Rule rule, JoinLog log) {
        int missing = 0;
        int others = 0;
        for (Entry entry : entries) {
            boolean isMissing = entry.placed < entry.piece.getMin();
            JoinRefusal refusal = !entry.piece.mayStand(zone) ? JoinRefusal.ZONE
                    : entry.piece.getMax() > 0 && entry.placed >= entry.piece.getMax() ? JoinRefusal.MAX_REACHED : null;
            if (refusal != null) {
                for (Shape shape : entry.shapes) {
                    log.refuse(shape.option.key(), at.door, null, refusal);
                }
            } else if (isMissing) {
                order[missing++] = entry;
            } else if (!required) {
                rest[others++] = entry;
            }
        }
        System.arraycopy(rest, 0, order, missing, others);
        sort(0, missing, rng);
        sort(missing, missing + others, rng);
        for (int next = 0; next < missing + others; next++) {
            for (Shape shape : order[next].shuffled(rng)) {
                Joined joined = join(shape, rng, at, rule, log);
                if (joined != null) {
                    order[next].placed++;
                    return joined;
                }
            }
        }
        return null;
    }

    private static Joined join(Shape shape, RNG rng, Exit at, Rule rule, JoinLog log) {
        boolean matches = false;
        int first = rng.nextInt(shape.doors.size());
        for (int index = 0; index < shape.doors.size(); index++) {
            int door = (first + index) % shape.doors.size();
            if (!shape.doors.get(door).matches(at.door)) {
                continue;
            }
            for (BlockFace front : at.fronts(rng, shape.doors.get(door))) {
                matches = true;
                FittedPiece piece = FittedPiece.joined(shape.option, shape.doors, door, at, front);
                JoinRefusal refusal = rule.refuses(piece, door);
                if (refusal == null) {
                    return new Joined(piece, door);
                }
                log.refuse(shape.option.key(), at.door, piece, refusal);
            }
        }
        if (!matches) {
            log.refuse(shape.option.key(), at.door, null, JoinRefusal.NO_MATCHING_DOOR);
        }
        return null;
    }

    /** Puts a part of the order at random, the heavier ones more often first. Weights are never added up, so none is too large. */
    private void sort(int from, int to, RNG rng) {
        for (int index = from; index < to; index++) {
            order[index].place = -Math.log(1 - rng.nextDouble()) / Math.max(1, order[index].piece.getWeight());
        }
        for (int index = from + 1; index < to; index++) {
            Entry entry = order[index];
            int before = index;
            while (before > from && order[before - 1].place > entry.place) {
                order[before] = order[before - 1];
                before--;
            }
            order[before] = entry;
        }
    }

    /** What a piece has to keep to besides its doors. */
    interface Rule {
        /**
         * @param through which of its doors it would be joined at
         * @return null when the piece may stand there
         */
        JoinRefusal refuses(FittedPiece piece, int through);
    }

    /**
     * Where a piece goes on from.
     *
     * @param door  in world positions
     * @param box   that of the piece the door belongs to
     * @param front the side that piece faces
     * @param land  the ground of a column, for pieces that follow it; null where there are none
     */
    record Exit(PieceDoor door, LayoutBox box, BlockFace front, IntBinaryOperator land) {
        /** The sides the front of an object may face to go on by {@code in}. A door in a wall leaves one, which it works out itself. */
        private List<BlockFace> fronts(RNG rng, PieceDoor in) {
            if (!door.isFlat()) {
                return List.of(front);
            }
            List<BlockFace> fronts = new ArrayList<>();
            int first = door.turns() ? rng.nextInt(DungeonFloor.SIDES.length) : 0;
            for (int turn = 0; turn < (door.turns() ? DungeonFloor.SIDES.length : 1); turn++) {
                BlockFace turned = front.turned(first + turn);
                if (in.turned(turned).fills(door)) {
                    fronts.add(turned);
                }
            }
            return fronts;
        }
    }

    /** @param doors as listed for the object, unturned */
    record Shape(PieceDraw.Option option, List<PieceDoor> doors) {
    }

    /** @param through which of its doors the piece was joined at */
    record Joined(FittedPiece piece, int through) {
    }

    private static final class Entry {
        private final IrisLayoutPiece piece;
        private final Shape[] shapes;
        private final Shape[] shuffled;
        private double place;
        private int placed;

        private Entry(IrisLayoutPiece piece, Shape[] shapes) {
            this.piece = piece;
            this.shapes = shapes;
            this.shuffled = shapes.clone();
        }

        private Shape[] shuffled(RNG rng) {
            System.arraycopy(shapes, 0, shuffled, 0, shapes.length);
            for (int index = shuffled.length - 1; index > 0; index--) {
                int other = rng.nextInt(index + 1);
                Shape swapped = shuffled[index];
                shuffled[index] = shuffled[other];
                shuffled[other] = swapped;
            }
            return shuffled;
        }
    }
}
