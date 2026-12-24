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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.generation.procedural.built.BuildSite;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CanvasSiteTest {
    private static final BuildBlock STAIR = BuildBlock.of("wall", BlockShape.facing(BlockForm.STAIRS, BlockFace.SOUTH));

    private final PartCanvas canvas = new PartCanvas();
    private final CanvasSite site = new CanvasSite(canvas,
            new PartFill(canvas, PartMode.ADD, canvas.role("main"), 0, 1, PartPattern.RANDOM, 3, 0, 1, false), 10, 64, -5,
            new BuildBox(8, 64, -9, 12, 67, -1), condition -> true);

    @Test
    public void turningASiteTurnsPositionsAndTheSideBlocksFaceTogether() {
        site.turned(1).put(0, 0, 3, STAIR);
        site.turned(2).put(0, 1, 3, STAIR);
        site.turned(3).put(0, 2, 3, STAIR);

        assertEquals(BlockFace.WEST, canvas.built(PartCanvas.key(7, 64, -5)).shape().facing());
        assertEquals(BlockFace.NORTH, canvas.built(PartCanvas.key(10, 65, -8)).shape().facing());
        assertEquals(BlockFace.EAST, canvas.built(PartCanvas.key(13, 66, -5)).shape().facing());
    }

    @Test
    public void aTurnedAndMovedSiteSeesTheParentWhereItDraws() {
        for (int quarters = 0; quarters < 4; quarters++) {
            PartCanvas drawn = new PartCanvas();
            CanvasSite onDrawn = new CanvasSite(drawn, new PartFill(drawn, PartMode.ADD, 0, 0, 1, PartPattern.RANDOM, 3, 0, 1, false),
                    10, 64, -5, new BuildBox(8, 64, -9, 12, 67, -1), condition -> true);
            drawn.role("main");
            BuildSite turned = onDrawn.turned(quarters).movedBy(2, 1, 0);
            BuildBox parent = turned.parent();

            turned.put(parent.minX(), parent.minY(), parent.minZ(), BuildBlock.of("main"));
            turned.put(parent.maxX(), parent.maxY(), parent.maxZ(), BuildBlock.of("main"));

            for (long key : drawn.cells().keySet()) {
                assertTrue(Set.of(8, 12).contains(PartCanvas.x(key)));
                assertTrue(Set.of(64, 67).contains(PartCanvas.y(key)));
                assertTrue(Set.of(-9, -1).contains(PartCanvas.z(key)));
            }
            assertEquals(2, drawn.cells().size());
        }
    }

    @Test
    public void aLaterPartReplacesTheCutBlockAndItsShape() {
        site.put(0, 0, 0, STAIR);
        canvas.place(10, 64, -5, PartMode.ADD, new PartCanvas.Cell(0, 0, PartCanvas.Axis.NONE, 1, 0));

        assertNull(canvas.built(PartCanvas.key(10, 64, -5)));
    }

    @Test
    public void clearedPositionsStayEmptyUntilSomethingIsPlacedThere() {
        site.put(0, 0, 0, STAIR);
        site.clear(0, 0, 0);
        site.clear(1, 0, 0);
        site.put(1, 0, 0, STAIR);

        assertEquals(Set.of(PartCanvas.key(10, 64, -5)), canvas.cleared());
        assertEquals(Set.of(PartCanvas.key(11, 64, -5)), canvas.cells().keySet());
    }
}
