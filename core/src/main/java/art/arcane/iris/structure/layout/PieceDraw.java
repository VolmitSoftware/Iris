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

import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/** Draws objects from a layout's entries by weight, within each entry's zone and limits. Entries nothing can be placed of are left out. */
public final class PieceDraw {
    /** A zone every entry may stand in, for drawing objects before their spots are known. */
    public static final double ANYWHERE = -1D;

    private final List<Entry> entries = new ArrayList<>();

    public PieceDraw(List<IrisLayoutPiece> pieces, PieceCatalog catalog) {
        for (IrisLayoutPiece piece : pieces) {
            List<Option> options = new ArrayList<>();
            for (String key : piece.getPlace()) {
                PieceSize size = catalog.size(key);
                if (size != null) {
                    options.add(new Option(key, size, piece));
                }
            }
            if (!options.isEmpty()) {
                entries.add(new Entry(piece, List.copyOf(options)));
            }
        }
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Whether every entry has a maximum, so that there may be none left to draw. */
    boolean runsOut() {
        return entries.stream().allMatch(entry -> entry.piece.getMax() > 0);
    }

    /** How many objects the entries ask for at least. */
    public int minimum() {
        return entries.stream().mapToInt(entry -> entry.piece.getMin()).sum();
    }

    /** The widest object is this wide. */
    public int width() {
        return entries.stream().flatMap(entry -> entry.options.stream()).mapToInt(option -> option.size().width()).max().orElse(0);
    }

    public int depth() {
        return entries.stream().flatMap(entry -> entry.options.stream()).mapToInt(option -> option.size().depth()).max().orElse(0);
    }

    /** The largest object of the entries that may stand any number of times, or of all when each of them has a limit. */
    public PieceSize common() {
        List<Entry> open = entries.stream().filter(entry -> entry.piece.getMax() <= 0).toList();
        int width = 0;
        int depth = 0;
        for (Entry entry : open.isEmpty() ? entries : open) {
            for (Option option : entry.options) {
                width = Math.max(width, option.size().width());
                depth = Math.max(depth, option.size().depth());
            }
        }
        return new PieceSize(width, depth, 1, 0);
    }

    /** How wide an object is on average, counting each entry by its weight. */
    public double typicalWidth() {
        return typical(PieceSize::width);
    }

    public double typicalDepth() {
        return typical(PieceSize::depth);
    }

    private double typical(ToIntFunction<PieceSize> side) {
        double sum = 0;
        double weights = 0;
        for (Entry entry : entries) {
            double weight = (double) Math.max(1, entry.piece.getWeight()) / entry.options.size();
            for (Option option : entry.options) {
                sum += weight * side.applyAsInt(option.size());
                weights += weight;
            }
        }
        return weights == 0 ? 0 : sum / weights;
    }

    /**
     * One object for a spot; null when every entry that may stand there has reached its limit. Entries that still miss some
     * of their minimum come first.
     *
     * @param zone where the spot is, from the middle (0) to the edge (1)
     */
    public Option draw(RNG rng, double zone) {
        Option missing = draw(rng, zone, true);
        return missing == null ? draw(rng, zone, false) : missing;
    }

    /** How likely an object is for the spot, all entries together; 0 when none may stand there. */
    int weight(double zone, boolean missing) {
        int total = 0;
        for (Entry entry : entries) {
            total += entry.weight(zone, missing);
        }
        return total;
    }

    static boolean isInZone(List<Double> allowed, double zone) {
        return allowed == null || allowed.size() < 2 || zone >= allowed.get(0) && zone <= allowed.get(1);
    }

    private Option draw(RNG rng, double zone, boolean missing) {
        int total = weight(zone, missing);
        if (total == 0) {
            return null;
        }
        int drawn = rng.nextInt(total);
        for (Entry entry : entries) {
            drawn -= entry.weight(zone, missing);
            if (drawn < 0) {
                return entry.option(rng);
            }
        }
        return null;
    }

    /** One object of every entry that still misses some of its minimum. */
    public List<Option> missing(RNG rng) {
        List<Option> missing = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.placed < entry.piece.getMin()) {
                missing.add(entry.option(rng));
            }
        }
        return missing;
    }

    /** How many objects are still missing from the entries' minimums. */
    int missing() {
        return entries.stream().mapToInt(entry -> Math.max(0, entry.piece.getMin() - entry.placed)).sum();
    }

    /** How many objects stand beyond what the entries ask for at least. */
    int extra() {
        return entries.stream().mapToInt(entry -> Math.max(0, entry.placed - entry.piece.getMin())).sum();
    }

    /** The entries that still miss some of their minimum. */
    List<IrisLayoutPiece> lacking() {
        return entries.stream().filter(entry -> entry.placed < entry.piece.getMin()).map(entry -> entry.piece).toList();
    }

    /** Whether the object's entry still misses some of its minimum. */
    boolean lacks(Option option) {
        return entries.stream().anyMatch(entry -> entry.piece == option.entry() && entry.placed < entry.piece.getMin());
    }

    /** All objects of the entry an object was drawn from: that one first, then the others from the smallest on. */
    List<Option> choices(Option drawn) {
        List<Option> choices = new ArrayList<>();
        entries.stream().filter(entry -> entry.piece == drawn.entry()).forEach(entry -> choices.addAll(entry.options));
        choices.sort(Comparator.comparing((Option option) -> option != drawn).thenComparingInt(option -> option.size().width() * option.size().depth()));
        return choices;
    }

    /** Whether the object's entry is still below its maximum. */
    public boolean allows(Option option) {
        return entries.stream().anyMatch(entry -> entry.piece == option.entry() && entry.isOpen());
    }

    /** Counts an object toward its entry's limits, once it stands. */
    public void place(Option option) {
        count(option, 1);
    }

    /** Forgets an object that was placed. */
    void remove(Option option) {
        count(option, -1);
    }

    private void count(Option option, int more) {
        for (Entry entry : entries) {
            if (entry.piece == option.entry()) {
                entry.placed += more;
            }
        }
    }

    /** @param entry the settings it was drawn from */
    public record Option(String key, PieceSize size, IrisLayoutPiece entry) {
        /** Whether the entry may stand {@code zone} out from the middle (0) to the edge (1). */
        public boolean stands(double zone) {
            return entry.mayStand(zone);
        }
    }

    private static final class Entry {
        private final IrisLayoutPiece piece;
        private final List<Option> options;
        private int placed;

        private Entry(IrisLayoutPiece piece, List<Option> options) {
            this.piece = piece;
            this.options = options;
        }

        private Option option(RNG rng) {
            return options.size() == 1 ? options.getFirst() : options.get(rng.nextInt(options.size()));
        }

        private boolean isOpen() {
            return piece.getMax() <= 0 || placed < piece.getMax();
        }

        private int weight(double zone, boolean missing) {
            boolean open = missing ? placed < piece.getMin() : isOpen();
            return open && (zone == ANYWHERE || piece.mayStand(zone)) ? Math.max(1, piece.getWeight()) : 0;
        }
    }
}
