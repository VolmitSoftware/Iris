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

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;

public class EdgeJoinerTest {
    private static final int[] HERE = {0, 0, 0};

    /** The rule written out block by block, for every step in all kinds of surroundings. */
    @Test
    public void aStepIsHeldWhenBlocksBesideItLeadOver() {
        assertEquals("12 edges and 8 corners", 20, EdgeJoiner.STEPS.size());
        Random random = new Random(11L);
        for (int run = 0; run < 20_000; run++) {
            int around = random.nextInt(1 << 27) & (random.nextBoolean() ? random.nextInt(1 << 27) : -1);
            for (EdgeJoiner.Step step : EdgeJoiner.STEPS) {
                int[] offset = step.offset();
                boolean corner = Arrays.stream(offset).allMatch(axis -> axis != 0);
                boolean held = corner ? isHeldAtCorner(around, offset) : isHeldAtEdge(around, offset);
                assertEquals(Integer.toBinaryString(around) + " " + Arrays.toString(offset), held, step.isHeld(around));
                assertEquals(holds(around, offset), (around & step.end()) != 0);
            }
        }
    }

    private static boolean isHeldAtEdge(int around, int[] step) {
        if (leadsOver(around, HERE, step)) {
            return true;
        }
        int level = step[0] == 0 ? 0 : step[1] == 0 ? 1 : 2;
        for (int side = -1; side <= 1; side += 2) {
            int[] beside = new int[3];
            beside[level] = side;
            if (holds(around, beside) && holds(around, moved(moved(moved(beside, 0, step), 1, step), 2, step)) && leadsOver(around, beside, step)) {
                return true;
            }
        }
        return false;
    }

    private static boolean leadsOver(int around, int[] at, int[] step) {
        for (int axis = 0; axis < 3; axis++) {
            if (step[axis] != 0 && holds(around, moved(at, axis, step))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHeldAtCorner(int around, int[] step) {
        for (int axis = 0; axis < 3; axis++) {
            int[] before = step.clone();
            before[axis] = 0;
            if (holds(around, moved(HERE, axis, step)) || holds(around, before)) {
                return true;
            }
        }
        return false;
    }

    private static boolean holds(int around, int[] at) {
        return (around & EdgeJoiner.bit(at[0], at[1], at[2])) != 0;
    }

    private static int[] moved(int[] at, int axis, int[] step) {
        int[] moved = at.clone();
        moved[axis] += step[axis];
        return moved;
    }
}
