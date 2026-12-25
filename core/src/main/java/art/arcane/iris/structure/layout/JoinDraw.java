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

import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Finds hand-built objects that go on where a door ends, by weight, zone and how many of each may stand. Objects without listed doors are left out. */
final class JoinDraw {
    private final List<Entry> entries = new ArrayList<>();

    JoinDraw(List<IrisLayoutPiece> pieces, PieceCatalog catalog) {
        for (IrisLayoutPiece piece : pieces) {
            List<Shape> shapes = new ArrayList<>();
            for (String key : piece.getPlace()) {
                PieceCatalog.PieceSize size = catalog.size(key);
                List<PieceDoor> doors = size == null ? List.of() : catalog.doors(key);
                if (!doors.isEmpty()) {
                    shapes.add(new Shape(new PieceDraw.Option(key, size, piece), doors));
                }
            }
            if (!shapes.isEmpty()) {
                entries.add(new Entry(piece, List.copyOf(shapes)));
            }
        }
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    /** How many pieces are missing until every entry has its minimum. */
    int missing() {
        return entries.stream().mapToInt(entry -> Math.max(0, entry.piece.getMin() - entry.placed)).sum();
    }

    /** One door of every kind and size there is. */
    List<PieceDoor> openings() {
        List<PieceDoor> openings = new ArrayList<>();
        for (Entry entry : entries) {
            for (Shape shape : entry.shapes) {
                for (PieceDoor door : shape.doors) {
                    if (openings.stream().noneMatch(door::matches)) {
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
        return entries.isEmpty() ? null : ordered(entries, rng).getFirst().shapes(rng).getFirst();
    }

    /**
     * Joins the first object that fits to a door and counts it.
     *
     * @param zone     how far into the site it stands, from the start (0) to the end (1)
     * @param required whether only entries that miss some of their minimum may be taken
     * @param to       the door it goes on from, in world positions
     * @param wall     the columns of the piece that door belongs to
     * @param rule     what else has to hold
     * @return null when nothing fits
     */
    Joined join(RNG rng, double zone, boolean required, PieceDoor to, LayoutBounds wall, Rule rule, JoinLog log) {
        List<Entry> missing = new ArrayList<>();
        List<Entry> others = new ArrayList<>();
        for (Entry entry : entries) {
            boolean isMissing = entry.placed < entry.piece.getMin();
            JoinRefusal refusal = !entry.piece.mayStand(zone) ? JoinRefusal.ZONE
                    : entry.piece.getMax() > 0 && entry.placed >= entry.piece.getMax() ? JoinRefusal.MAX_REACHED : null;
            if (refusal != null) {
                entry.shapes.forEach(shape -> log.refuse(shape.option.key(), to, null, refusal));
            } else if (isMissing || !required) {
                (isMissing ? missing : others).add(entry);
            }
        }
        List<Entry> order = ordered(missing, rng);
        order.addAll(ordered(others, rng));
        for (Entry entry : order) {
            for (Shape shape : entry.shapes(rng)) {
                Joined joined = join(shape, rng, to, wall, rule, log);
                if (joined != null) {
                    entry.placed++;
                    return joined;
                }
            }
        }
        return null;
    }

    private static Joined join(Shape shape, RNG rng, PieceDoor to, LayoutBounds wall, Rule rule, JoinLog log) {
        boolean matches = false;
        int first = rng.nextInt(shape.doors.size());
        for (int index = 0; index < shape.doors.size(); index++) {
            int door = (first + index) % shape.doors.size();
            if (!shape.doors.get(door).matches(to)) {
                continue;
            }
            matches = true;
            FittedPiece piece = FittedPiece.joined(shape.option, shape.doors, door, to, wall);
            JoinRefusal refusal = rule.refuses(piece, door);
            if (refusal == null) {
                return new Joined(piece, door);
            }
            log.refuse(shape.option.key(), to, piece.box(), refusal);
        }
        if (!matches) {
            log.refuse(shape.option.key(), to, null, JoinRefusal.NO_MATCHING_DOOR);
        }
        return null;
    }

    /** In random order, the heavier ones more often first. Weights are never added up, so none is too large. */
    private static List<Entry> ordered(List<Entry> entries, RNG rng) {
        record Drawn(Entry entry, double place) {
        }
        List<Drawn> drawn = new ArrayList<>();
        for (Entry entry : entries) {
            drawn.add(new Drawn(entry, -Math.log(1 - rng.nextDouble()) / Math.max(1, entry.piece.getWeight())));
        }
        drawn.sort(Comparator.comparingDouble(Drawn::place));
        List<Entry> ordered = new ArrayList<>();
        drawn.forEach(next -> ordered.add(next.entry));
        return ordered;
    }

    /** What a piece has to keep to besides its doors. */
    interface Rule {
        /**
         * @param through which of its doors it would be joined at
         * @return null when the piece may stand there
         */
        JoinRefusal refuses(FittedPiece piece, int through);
    }

    /** @param doors as listed for the object, unturned */
    record Shape(PieceDraw.Option option, List<PieceDoor> doors) {
    }

    /** @param through which of its doors the piece was joined at */
    record Joined(FittedPiece piece, int through) {
    }

    private static final class Entry {
        private final IrisLayoutPiece piece;
        private final List<Shape> shapes;
        private int placed;

        private Entry(IrisLayoutPiece piece, List<Shape> shapes) {
            this.piece = piece;
            this.shapes = shapes;
        }

        private List<Shape> shapes(RNG rng) {
            List<Shape> shuffled = new ArrayList<>(shapes);
            for (int index = shuffled.size() - 1; index > 0; index--) {
                Collections.swap(shuffled, index, rng.nextInt(index + 1));
            }
            return shuffled;
        }
    }
}
