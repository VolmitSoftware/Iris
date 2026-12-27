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
package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The boxes that stand in for hash tables of positions know the same positions. */
public class BlockBoxesTest {
    @Test
    public void bitsAreTakenWhereASetHasThem() {
        Random random = new Random(3L);
        for (int run = 0; run < 100; run++) {
            LongOpenHashSet room = positions(random, 1 + random.nextInt(300));
            BlockBits bits = new BlockBits(room);
            Set<Long> taken = new HashSet<>();
            for (long key : room) {
                if (random.nextBoolean()) {
                    bits.add(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key));
                    taken.add(key);
                }
            }
            for (long key : room) {
                for (int step = 0; step < 27; step++) {
                    int x = PartCanvas.x(key) + step % 3 - 1;
                    int y = PartCanvas.y(key) + step / 3 % 3 - 1;
                    int z = PartCanvas.z(key) + step / 9 - 1;
                    assertEquals(taken.contains(PartCanvas.key(x, y, z)), bits.has(x, y, z));
                }
            }
            assertFalse(bits.has(9_999, 0, 0));
        }
        assertFalse(new BlockBits(new LongOpenHashSet()).has(0, 0, 0));
    }

    @Test
    public void everyPlaceAndItsNeighboursHaveNumbersOfTheirOwn() {
        Random random = new Random(4L);
        for (int run = 0; run < 100; run++) {
            LongOpenHashSet blocks = positions(random, 1 + random.nextInt(60));
            BlockGrid grid = new BlockGrid(ReachedBox.around(blocks));
            Set<Long> around = new HashSet<>();
            Set<Integer> numbers = new HashSet<>();
            for (long key : blocks) {
                int index = grid.index(key);
                assertEquals(key, grid.key(index));
                for (int step = 0; step < 27; step++) {
                    int stepX = step % 3 - 1;
                    int stepY = step / 3 % 3 - 1;
                    int stepZ = step / 9 - 1;
                    long beside = PartCanvas.key(PartCanvas.x(key) + stepX, PartCanvas.y(key) + stepY, PartCanvas.z(key) + stepZ);
                    int number = index + grid.step(stepX, stepY, stepZ);
                    assertEquals(beside, grid.key(number));
                    assertTrue(number >= 0 && number < grid.size());
                    around.add(beside);
                    numbers.add(number);
                }
            }
            assertEquals(around.size(), numbers.size());
        }
    }

    private static LongOpenHashSet positions(Random random, int count) {
        int size = 1 + random.nextInt(50);
        int fromX = random.nextInt(200) - 100;
        int fromY = random.nextInt(200) - 100;
        int fromZ = random.nextInt(200) - 100;
        LongOpenHashSet positions = new LongOpenHashSet();
        for (int index = 0; index < count; index++) {
            positions.add(PartCanvas.key(fromX + random.nextInt(size), fromY + random.nextInt(size), fromZ + random.nextInt(size)));
        }
        return positions;
    }
}
