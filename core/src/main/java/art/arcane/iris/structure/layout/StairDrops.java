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

import java.util.Arrays;
import java.util.List;

/** How far down hand-built pieces lead when they follow each other door to door. */
final class StairDrops {
    private static final int DEEPEST = 256;
    private static final int NEVER = Integer.MAX_VALUE;

    /** The fewest pieces that go down exactly so many blocks. */
    private final int[] pieces = new int[DEEPEST + 1];

    StairDrops(List<IrisLayoutPiece> entries, PieceCatalog catalog) {
        Arrays.fill(pieces, NEVER);
        pieces[0] = 0;
        int[] drops = entries.stream().flatMap(entry -> entry.getPlace().stream()).map(catalog::doors)
                .flatMapToInt(doors -> doors.stream().flatMapToInt(high -> doors.stream().mapToInt(low -> high.y() - low.y())))
                .filter(drop -> drop > 0 && drop <= DEEPEST).distinct().toArray();
        for (int depth = 1; depth <= DEEPEST; depth++) {
            for (int drop : drops) {
                if (drop <= depth && pieces[depth - drop] != NEVER) {
                    pieces[depth] = Math.min(pieces[depth], pieces[depth - drop] + 1);
                }
            }
        }
    }

    boolean reaches(int depth, int most) {
        return depth >= 0 && depth <= DEEPEST && pieces[depth] <= most;
    }

    /** The least depth from {@code depth} on that so many pieces reach; {@code depth} itself when they reach none. */
    int from(int depth, int most) {
        for (int reached = depth; reached <= DEEPEST; reached++) {
            if (reaches(reached, most)) {
                return reached;
            }
        }
        return depth;
    }
}
