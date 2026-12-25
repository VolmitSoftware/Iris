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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.probe.browser.PreviewPack;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Every view of a cave shows the same cave, whatever its size and its step. */
public final class CaveSampleTest {
    private static final int SIZE = 48;
    private static final String NOISE = "{'noise': {'enabled': true, 'verticalRange': {'min': 0, 'max': 200}, 'sampleStep': 2, 'densityThreshold': "
            + "{'min': 0.05, 'max': 0.05}}}";
    private static final String LAKES = "{'biome': 'pond', 'allowFluid': true, 'fluid': 'WATER', 'fluidLevel': 0, 'fluidMinDepthBelowSurface': 0,"
            + "'allowLava': false, 'depth': {'min': -60, 'max': 40}, 'cavern': {'size': 24, 'height': 24, 'coverage': 0.3, 'roughness': 1}}";
    private static final String NEEDLES = "{'biome': 'ice', 'depth': {'min': -60, 'max': 60}, 'cavern': {'size': 48, 'height': 40, 'coverage': 0.6,"
            + "'pillars': {'spacing': 8, 'thickness': 4, 'flare': 1, 'vertical': 8, 'biome': 'frost', 'forms': []}}}";
    private static final String HALLS = "{'biome': 'ice', 'depth': {'min': -60, 'max': 60}, 'cavern': {'size': 32, 'height': 24, 'coverage': 0.55,"
            + "'pillars': {'spacing': 14, 'thickness': 5, 'biome': 'basalt', 'forms': [{'shape': 'COLUMN'}]}}}";

    private final PreviewPack pack = new PreviewPack();

    public CaveSampleTest() {
        pack.put("dimensions/world.json", "{'dimensionHeight': {'min': -64, 'max': 192}, 'fluidHeight': 40}".replace('\'', '"'));
    }

    @Test
    public void aLayerIsPartOfTheWholeAndOnlyLosesLooseRock() {
        for (String document : List.of(NOISE, LAKES, NEEDLES, HALLS)) {
            CaveSample cave = cave(document);
            byte[] whole = cells(cave, SIZE, SIZE, 1);
            int opened = 0;
            for (int layer = 0; layer < SIZE; layer++) {
                CaveSample.View view = cave.view(new CaveSample.Box(-20, -40 + layer, 9, SIZE, 1, SIZE, 1));
                byte[] alone = view.cells();
                for (int index = 0; index < alone.length; index++) {
                    byte inside = whole[layer * alone.length + index];
                    if (alone[index] == inside) {
                        continue;
                    }
                    assertTrue(document, isRock(alone[index]) && !isRock(inside));
                    opened++;
                }
            }
            assertEquals(document, document.equals(NEEDLES), opened > 0);
            assertFalse(document, hasLooseRock(whole));
        }
    }

    @Test
    public void aStepLeavesColumnsOut() {
        for (String document : List.of(NOISE, LAKES, HALLS)) {
            CaveSample cave = cave(document);
            byte[] whole = cells(cave, SIZE, SIZE, 1);
            for (int step : new int[]{2, 3, 4}) {
                int size = SIZE / step;
                byte[] sparse = cells(cave, size, SIZE, step);
                byte[] expected = new byte[sparse.length];
                for (int index = 0; index < expected.length; index++) {
                    expected[index] = whole[(index / size / size * SIZE + index / size % size * step) * SIZE + index % size * step];
                }
                assertArrayEquals(document + " " + step, expected, sparse);
            }
        }
    }

    @Test
    public void cellsNameTheirBiome() {
        assertEquals(List.of("ice", "basalt"), cave(HALLS).biomes());
        assertEquals("Rock, cave, the ground around a pillar and pillar", Set.of(0, 1 << 4 | 1, 2 << 4 | 1, 2 << 4 | 2), found(HALLS));
        assertTrue("Water that stays", found(LAKES).contains(1 << 4 | CavePreview.Cell.WATER.ordinal()));
        assertTrue("Water without a floor", found(LAKES).contains(1 << 4 | CavePreview.Cell.REJECTED.ordinal()));
    }

    @Test
    public void whatLiesOutsideTheWorldIsRock() {
        CaveSample.View view = cave(HALLS).view(new CaveSample.Box(0, -70, 0, SIZE, 6, SIZE, 1));
        assertArrayEquals(new byte[SIZE * SIZE * 6], view.cells());
    }

    private CaveSample cave(String document) {
        return pack.cave(document.replace('\'', '"'), "test", "world", 1337L, 1L, 54);
    }

    private Set<Integer> found(String document) {
        Set<Integer> found = new TreeSet<>();
        for (byte cell : cells(cave(document), SIZE, SIZE, 1)) {
            found.add((int) cell);
        }
        return found;
    }

    private static byte[] cells(CaveSample cave, int side, int height, int step) {
        CaveSample.View view = cave.view(new CaveSample.Box(-20, -40, 9, side, height, side, step));
        for (int piece = view.pieces() - 1; piece >= 0; piece--) {
            view.carve(piece);
        }
        return view.cells();
    }

    private static boolean isRock(byte cell) {
        int kind = cell & 15;
        return kind == CavePreview.Cell.ROCK.ordinal() || kind == CavePreview.Cell.PILLAR.ordinal();
    }

    /** Whether a piece of rock that would be opened touches no side of the view. */
    private static boolean hasLooseRock(byte[] cells) {
        boolean[] seen = new boolean[cells.length];
        int[] low = new int[3];
        int[] high = new int[3];
        for (int start = 0; start < cells.length; start++) {
            if (seen[start] || !isRock(cells[start])) {
                continue;
            }
            Arrays.fill(low, SIZE);
            Arrays.fill(high, 0);
            Deque<Integer> open = new ArrayDeque<>(List.of(start));
            seen[start] = true;
            while (!open.isEmpty()) {
                int at = open.poll();
                int[] place = {at % SIZE, at / SIZE % SIZE, at / SIZE / SIZE};
                for (int axis = 0, stride = 1; axis < 3; axis++, stride *= SIZE) {
                    low[axis] = Math.min(low[axis], place[axis]);
                    high[axis] = Math.max(high[axis], place[axis]);
                    for (int side = -1; side <= 1; side += 2) {
                        int next = at + side * stride;
                        if (place[axis] + side >= 0 && place[axis] + side < SIZE && !seen[next] && isRock(cells[next])) {
                            seen[next] = true;
                            open.add(next);
                        }
                    }
                }
            }
            boolean inside = true;
            for (int axis = 0; axis < 3; axis++) {
                inside &= low[axis] > 0 && high[axis] < SIZE - 1;
            }
            if (inside && high[0] - low[0] < LooseRock.WIDTH && high[1] - low[1] < LooseRock.WIDTH) {
                return true;
            }
        }
        return false;
    }
}
