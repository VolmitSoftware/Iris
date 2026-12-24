/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FieldPocketsTest {
    /** Hashes of what is left of a dome, by reach, pocket size, share, shell and seed. */
    private static final List<Carved> CARVED = List.of(
            new Carved(9, 3, 1, 0, 1, -1623634732100043428L),
            new Carved(9, 3, 0.4, 0, 2, -2315890461289558645L),
            new Carved(12, 1, 1, 0, 3, 508204292744902607L),
            new Carved(12, 2.5, 0.7, 2, 4, 8143359720001190291L),
            new Carved(11, 6.3, 1, 0, 5, -3045404989478069809L));

    private record Carved(int reach, double size, double share, double shell, long seed, long left) {
    }

    @Test
    public void boresTheSamePocketsForTheSameSeed() {
        List<Carved> now = CARVED.stream().map(carved -> {
            FieldGrid grid = dome(carved.reach());
            FieldPockets.carve(grid, carved.size(), carved.share(), carved.shell(), carved.seed(), ignored -> {
            });
            return new Carved(carved.reach(), carved.size(), carved.share(), carved.shell(), carved.seed(), hash(grid));
        }).toList();
        assertEquals(CARVED, now);
    }

    @Test
    public void looksOnlyAroundEachPocket() {
        FieldGrid grid = new FieldGrid(30, 60);
        grid.solidify((x, y, z) -> x * x + z * z <= 900);
        AtomicLong looked = new AtomicLong();
        FieldPockets.carve(grid, 3, 1, 0, 6, looked::addAndGet);
        assertTrue(looked + " blocks", looked.get() > 0 && looked.get() < PackLimits.MAX_PROCEDURAL_SAMPLES / 20);
    }

    private static FieldGrid dome(int reach) {
        FieldGrid grid = new FieldGrid(reach, reach);
        grid.solidify((x, y, z) -> x * x + y * y + z * z <= reach * reach);
        return grid;
    }

    private static long hash(FieldGrid grid) {
        long[] hash = {17};
        grid.forEachSolid((x, y, z) -> hash[0] = hash[0] * 1_000_003 + PartCanvas.key(x, y, z));
        return hash[0];
    }
}
