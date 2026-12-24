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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class PlacedStructurePieceTest {
    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void itsBlocksAreVisitedWhereTheyStandAndAirIsNot() {
        IrisObject wall = new IrisObject(3, 1, 1);
        wall.setUnsigned(0, 0, 0, B.getState("minecraft:stone"));
        wall.setUnsigned(2, 0, 0, B.getState("minecraft:air"));
        List<String> visited = new ArrayList<>();

        for (int turn : new int[]{0, 90}) {
            new PlacedStructurePiece(null, wall, 10, 20, 30, IrisObjectRotation.of(0, turn, 0), 0, 0, 0, 0, 0, 0)
                    .forEachBlock((x, y, z) -> visited.add(x + "," + y + "," + z));
        }

        assertEquals(List.of("9,20,30", "10,20,31"), visited);
    }
}
