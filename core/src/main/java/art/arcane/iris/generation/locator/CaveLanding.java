package art.arcane.iris.generation.locator;

import art.arcane.volmlib.util.math.Position2;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Picks the place to land for a cave biome: inside its patch instead of on the edge, under the highest ceiling. */
final class CaveLanding {
    static final int MOVE = 4;
    private static final int EDGE = 2;
    private static final int WIDE = 6;
    private static final int CHOICES = 8;

    private final BitSet[] columns = new BitSet[256];

    /** An open space in one column. The y is its lowest block. */
    record Gap(int x, int y, int z, int height) {
        int middle() {
            return y + (height - 1) / 2;
        }
    }

    private record Choice(Position2 chunk, int depth, int distance) {
    }

    /** The biome around a chunk: nearby chunks that lie further inside it, best first, and whether it is only a strip here. */
    record Patch(List<Position2> deeper, boolean strip) {
    }

    static Patch around(Position2 found, Predicate<Position2> sameBiome) {
        Map<Position2, Boolean> known = new HashMap<>();
        int least = depth(found, sameBiome, known);
        int widest = 0;
        List<Choice> choices = new ArrayList<>();
        for (int x = -MOVE; x <= MOVE; x++) {
            for (int z = -MOVE; z <= MOVE; z++) {
                Position2 chunk = new Position2(found.getX() + x, found.getZ() + z);
                int depth = depth(chunk, sameBiome, known);
                if (!known.get(chunk)) {
                    continue;
                }
                widest = Math.max(widest, depth);
                if (depth > least) {
                    choices.add(new Choice(chunk, depth, x * x + z * z));
                }
            }
        }
        choices.sort(Comparator.comparingInt((Choice choice) -> -choice.depth()).thenComparingInt(Choice::distance)
                .thenComparingInt((Choice choice) -> choice.chunk().getX()).thenComparingInt((Choice choice) -> choice.chunk().getZ()));
        return new Patch(choices.stream().limit(CHOICES).map(Choice::chunk).toList(), widest < WIDE);
    }

    private static int depth(Position2 chunk, Predicate<Position2> sameBiome, Map<Position2, Boolean> known) {
        int depth = 0;
        for (int x = -EDGE; x <= EDGE; x++) {
            for (int z = -EDGE; z <= EDGE; z++) {
                if (known.computeIfAbsent(new Position2(chunk.getX() + x, chunk.getZ() + z), sameBiome::test)) {
                    depth++;
                }
            }
        }
        return depth;
    }

    void open(int x, int y, int z) {
        int column = (z & 15) << 4 | x & 15;
        if (columns[column] == null) {
            columns[column] = new BitSet();
        }
        columns[column].set(y);
    }

    /** Open spaces by height. Of equal ones, the nearest to the given point comes first. */
    List<Gap> tallestFirst(int nearX, int nearY, int nearZ) {
        List<Gap> gaps = new ArrayList<>();
        for (int column = 0; column < columns.length; column++) {
            BitSet open = columns[column];
            for (int bottom = open == null ? -1 : open.nextSetBit(0); bottom >= 0; ) {
                int top = open.nextClearBit(bottom);
                gaps.add(new Gap(column & 15, bottom, column >> 4, top - bottom));
                bottom = open.nextSetBit(top);
            }
        }
        gaps.sort(Comparator.comparingInt((Gap gap) -> -gap.height()).thenComparingInt((Gap gap) -> {
            int x = gap.x() - nearX;
            int y = gap.y() - nearY;
            int z = gap.z() - nearZ;
            return x * x + y * y + z * z;
        }));
        return gaps;
    }
}
