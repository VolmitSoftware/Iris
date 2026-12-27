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

package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InhabitedChunksTest {
    private final InhabitedChunks chunks = new InhabitedChunks();

    @Test
    public void everyLoadedChunkWaitsAndTheNearestComeFirst() {
        List<Position2> loaded = view(-10, 10);

        List<Position2> waiting = InhabitedChunks.nearest(chunks.waiting(loaded), 3, -2, 1_000);

        assertEquals(21 * 21, waiting.size());
        assertEquals(new Position2(3, -2), waiting.getFirst());
        assertEquals(new Position2(-10, 10), waiting.getLast());
    }

    @Test
    public void aPassTakesNoMoreThanItsShareAndTheNextOneTheRest() {
        List<Position2> loaded = view(-2, 2);
        List<Position2> first = List.copyOf(InhabitedChunks.nearest(chunks.waiting(loaded), 0, 0, 9));
        first.forEach(chunk -> chunks.add(chunk.getX(), chunk.getZ()));

        List<Position2> second = chunks.waiting(loaded);

        assertEquals(9, first.size());
        assertEquals(16, second.size());
        assertTrue(second.stream().noneMatch(first::contains));
    }

    @Test
    public void anUnloadedOrRegeneratedChunkIsAskedAgain() {
        chunks.add(0, 0);
        chunks.add(1, 0);
        chunks.keepLoaded(List.of(new Position2(0, 0)));

        assertTrue(chunks.contains(0, 0));
        assertFalse(chunks.contains(1, 0));

        chunks.remove(0, 0);
        assertEquals(List.of(new Position2(0, 0)), chunks.waiting(List.of(new Position2(0, 0))));
    }

    private static List<Position2> view(int from, int to) {
        List<Position2> loaded = new ArrayList<>();
        for (int x = from; x <= to; x++) {
            for (int z = from; z <= to; z++) {
                loaded.add(new Position2(x, z));
            }
        }
        return loaded;
    }
}
