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

package art.arcane.iris.generation.procedural.built;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class OpeningShapeTest {
    /** The rows from the top down: glass as o, stairs as / and \ by the side they are on, wall as #. */
    private static List<String> drawn(OpeningShape shape, int width, int height) {
        OpeningShape fitting = shape.fitting(width, height);
        List<String> rows = new ArrayList<>();
        for (int up = 0; up < height; up++) {
            StringBuilder row = new StringBuilder();
            for (int across = 0; across < width; across++) {
                boolean left = 2 * across < width - 1;
                row.append(switch (fitting.cell(across, up, width, height)) {
                    case OPEN -> 'o';
                    case WALL -> '#';
                    case UPPER_STAIRS -> left ? '/' : '\\';
                    case LOWER_STAIRS -> left ? '\\' : '/';
                });
            }
            rows.add(row.toString());
        }
        Collections.reverse(rows);
        return rows;
    }

    @Test
    public void anArchRoundsOffTheTopCorners() {
        assertEquals(List.of("/\\", "oo"), drawn(OpeningShape.ARCHED, 2, 2));
        assertEquals(List.of("/oo\\", "oooo", "oooo"), drawn(OpeningShape.ARCHED, 4, 3));
    }

    @Test
    public void aPointedOpeningEndsInATip() {
        assertEquals(List.of("#o#", "/o\\", "ooo"), drawn(OpeningShape.POINTED, 3, 3));
        assertEquals(List.of("#/\\#", "/oo\\", "oooo"), drawn(OpeningShape.POINTED, 4, 3));
        assertEquals(List.of("##o##", "#/o\\#", "/ooo\\", "ooooo"), drawn(OpeningShape.POINTED, 5, 4));
    }

    @Test
    public void aRoundOpeningHasAllCornersClosed() {
        assertEquals(List.of("/o\\", "ooo", "\\o/"), drawn(OpeningShape.ROUND, 3, 3));
        assertEquals(List.of("/oo\\", "oooo", "\\oo/"), drawn(OpeningShape.ROUND, 4, 3));
        assertEquals(List.of("#/o\\#", "/ooo\\", "ooooo", "\\ooo/", "#\\o/#"), drawn(OpeningShape.ROUND, 5, 5));
    }

    @Test
    public void smallOpeningsTakeTheNearestShape() {
        for (OpeningShape shape : OpeningShape.values()) {
            assertEquals(List.of("o", "o", "o"), drawn(shape, 1, 3));
            assertEquals(List.of("ooo"), drawn(shape, 3, 1));
        }
        assertEquals(OpeningShape.ARCHED, OpeningShape.ROUND.fitting(2, 4));
        assertEquals(OpeningShape.ARCHED, OpeningShape.POINTED.fitting(5, 3));
    }
}
