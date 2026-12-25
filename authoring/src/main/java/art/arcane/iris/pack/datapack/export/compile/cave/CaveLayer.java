package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.pack.datapack.export.ir.Field;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Caves between two heights. {@code index} is the position of a column's profile, or the one after the last where nothing carves.
 * Noise moves the top by up to {@code roll} blocks around {@code maxY - roll}.
 */
public record CaveLayer(Field index, List<CaveSource> profiles, int minY, int maxY, int roll) {
    public CaveLayer {
        Objects.requireNonNull(index);
        profiles = List.copyOf(profiles);
        if (profiles.isEmpty()) {
            throw new IllegalArgumentException("Cave layer Y " + minY + ".." + maxY + " has no profile");
        }
    }

    public Field select(Function<CaveSource, Field> compiler, Field uncovered) {
        return select(index, profiles.stream().map(compiler).toList(), uncovered);
    }

    /** Picks one of {@code values}, which hold one field for each profile, with an index like that of this layer. */
    Field select(Field owner, List<Field> values, Field uncovered) {
        List<Field> cases = new ArrayList<>(values);
        if (uncovered()) {
            cases.add(uncovered);
        }
        return cases.size() == 1 ? cases.getFirst() : new Field.Mux(owner, cases);
    }

    private boolean uncovered() {
        return index.range().max() >= profiles.size();
    }
}
