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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Draws roofs over what stands there before them. */
public class RoofDrawingTest {
    private static final int HOUSE = 5;
    private static final int WALLS = 4;
    private static final int WALL_TOP = 3;

    /** The notch of a stair or slab runs on under what stands on it. */
    @Test
    public void theRoofIsWholeUnderAWall() {
        for (double pitch : new double[]{0.5, 0.75, 1, 1.5}) {
            RoofSkirtTest.Memory site = new RoofSkirtTest.Memory();
            Mason mason = new Mason(site);
            RoofDrawing roof = drawn(mason, gable(pitch));
            int cut = 0;
            for (int x = -HOUSE; x <= HOUSE; x++) {
                cut += mason.isUncut(x, roof.topY(x, 0), 0) ? 0 : 1;
                mason.full(x, roof.topY(x, 0) + 1, 0, BuildRole.WALL);
            }
            roof.closeNotches((x, z) -> false, List.of(roof));

            assertTrue(cut > 0);
            for (int x = -HOUSE; x <= HOUSE; x++) {
                assertTrue("pitch " + pitch + " at " + x, mason.isUncut(x, roof.topY(x, 0), 0));
            }
        }
    }

    /** The ridge of a wing ends at the slope of the house, whose stairs are open toward the attic of the wing. */
    @Test
    public void aWingClosesTheNotchesItsRoofEndsAt() {
        int open = 0;
        for (double pitch : new double[]{0.5, 0.75, 1, 1.5}) {
            for (int start = 1; start <= HOUSE; start++) {
                RoofSkirtTest.Memory site = new RoofSkirtTest.Memory();
                Mason mason = new Mason(site);
                RoofDrawing house = roof(mason, gable(pitch), RoofWing.square(-3 * HOUSE, -HOUSE, 3 * HOUSE, HOUSE, 0, true, false, false));
                house.draw((x, y, z) -> false);
                RoofDrawing wing = roof(mason, gable(pitch), RoofWing.square(-3, start, 3, 3 * HOUSE, 0, false, false, false));
                wing.draw((x, y, z) -> false, house::isAt);
                open += openNotches(site, wing, start).size();
                wing.closeNotches((x, z) -> true, List.of(house, wing));

                assertEquals("pitch " + pitch + " from " + start, List.of(), openNotches(site, wing, start));
            }
        }
        assertTrue(open > 0);
    }

    private static List<String> openNotches(RoofSkirtTest.Memory site, RoofDrawing wing, int start) {
        List<String> open = new ArrayList<>();
        for (int x = -3; x <= 3; x++) {
            for (int y = 0; y < wing.undersideY(x, start); y++) {
                BuildBlock beside = site.blocks.get(new RoofSkirtTest.Spot(x, y, start - 1));
                if (!site.has(x, y, start) && !site.has(x, y + 1, start - 1) && beside != null && beside.shape().form() != BlockForm.FULL) {
                    open.add(x + " " + y);
                }
            }
        }
        return open;
    }

    /** A roof that leans over moves away from walls that end right under it. */
    @Test
    public void wallsGoOnUpToALeaningRoof() {
        for (int bend = 2; bend <= 4; bend++) {
            for (int toward = 0; toward < 4; toward++) {
                RoofSkirtTest.Memory site = new RoofSkirtTest.Memory();
                Mason mason = new Mason(site);
                List<int[]> walls = new ArrayList<>();
                for (int along = -WALLS; along <= WALLS; along++) {
                    walls.addAll(List.of(new int[]{along, -WALLS}, new int[]{along, WALLS}, new int[]{-WALLS, along}, new int[]{WALLS, along}));
                }
                walls.forEach(column -> {
                    for (int y = 0; y <= WALL_TOP; y++) {
                        mason.full(column[0], y, column[1], BuildRole.UPPER);
                    }
                });
                RoofDrawing roof = drawn(mason, new RoofStyle(RoofShape.HIP, RoofRidge.LONG, 1.75, 3, 4, 0, false, new RoofCurves(bend, toward, 0, false, 0, 4, 0, 0, 0), RoofOrnaments.NONE, false));
                roof.raiseWalls(0);

                int raised = 0;
                for (int[] column : walls) {
                    int stepX = Math.abs(column[0]) == WALLS ? Integer.signum(column[0]) : 0;
                    int stepZ = stepX == 0 ? Integer.signum(column[1]) : 0;
                    for (int y = WALL_TOP + 1; y < roof.topY(column[0], column[1]); y++) {
                        boolean open = !mason.has(column[0] + stepX, y, column[1] + stepZ);
                        assertTrue("bend " + bend + " toward " + toward + " at " + column[0] + " " + y + " " + column[1], !open || mason.has(column[0], y, column[1]));
                        raised += open ? 1 : 0;
                    }
                }
                assertTrue(raised > 0);
            }
        }
    }

    private static RoofDrawing drawn(Mason mason, RoofStyle style) {
        int half = style.shape() == RoofShape.HIP ? 7 : HOUSE;
        RoofDrawing roof = roof(mason, style, RoofWing.square(-half, -half, half, half, 0, false, false, false));
        roof.draw((x, y, z) -> false);
        return roof;
    }

    private static RoofDrawing roof(Mason mason, RoofStyle style, RoofWing wing) {
        RoofDrawing roof = new RoofDrawing(mason, BuildBox.standing(6 * HOUSE + 1, 1, 6 * HOUSE + 1).grown(style.overhang()), style);
        roof.add(wing);
        return roof;
    }

    private static RoofStyle gable(double pitch) {
        return new RoofStyle(RoofShape.GABLE, RoofRidge.LONG, pitch, 2, 0, 0, false, RoofCurves.NONE, RoofOrnaments.NONE, false);
    }
}
