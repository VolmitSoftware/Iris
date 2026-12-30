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

import art.arcane.iris.generation.runtime.MarkerSpot.Room;
import art.arcane.iris.pack.value.IrisPosition;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.DoubleStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class MarkerSpotTest {
    private static final IrisPosition BED = new IrisPosition(20, 65, 20);
    private final Map<IrisPosition, Room> blocks = new HashMap<>();

    @Test
    public void aMobStandsOnTheBlockOfItsMarker() {
        room();
        assertSame(BED, find());
    }

    @Test
    public void aShelfOverTheBedPutsTheMobBesideIt() {
        room();
        set(20, 67, 20, Room.BLOCKED);
        IrisPosition spot = find();
        assertEquals(64, spot.getY());
        assertEquals(1, Math.abs(spot.getX() - 20) + Math.abs(spot.getZ() - 20));
    }

    @Test
    public void aCarpetInALowCageHoldsTheMobItself() {
        room();
        set(25, 67, 25, Room.BLOCKED);
        assertEquals(new IrisPosition(25, 64, 25), MarkerSpot.find(new IrisPosition(25, 65, 25), 320, this::at));
    }

    @Test
    public void aWallKeepsTheMobInItsRoom() {
        room();
        set(20, 67, 20, Room.BLOCKED);
        for (int y = 65; y <= 68; y++) {
            set(21, y, 20, Room.BLOCKED);
            set(20, y, 21, Room.BLOCKED);
            set(20, y, 19, Room.BLOCKED);
        }
        assertEquals(new IrisPosition(19, 64, 20), find());
    }

    @Test
    public void aMobIsNeverPutIntoAnotherChunkOrIntoWater() {
        room();
        set(20, 67, 20, Room.BLOCKED);
        IrisPosition edge = new IrisPosition(16, 65, 20);
        set(16, 65, 20, Room.BLOCKED);
        set(16, 67, 20, Room.BLOCKED);
        assertEquals(1, MarkerSpot.find(edge, 320, this::at).getX() >> 4);
        for (int x = 16; x < 32; x++) {
            for (int z = 16; z < 32; z++) {
                if (x != 20 || z != 20) {
                    set(x, 65, z, Room.FLUID);
                    set(x, 66, z, Room.FLUID);
                }
            }
        }
        assertNull(find());
    }

    @Test
    public void aBuriedMarkerBringsNobody() {
        room();
        set(20, 66, 20, Room.BLOCKED);
        for (int[] side : new int[][]{{21, 20}, {19, 20}, {20, 21}, {20, 19}}) {
            set(side[0], 65, side[1], Room.BLOCKED);
        }
        assertNull(find());
        assertNull(MarkerSpot.find(new IrisPosition(20, 65, 20), 67, this::at));
    }

    @Test
    public void aRoofOnTheBlockPutsTheMobBesideIt() {
        room();
        set(20, 66, 20, Room.BLOCKED);
        IrisPosition spot = find();
        assertEquals(64, spot.getY());
        assertEquals(1, Math.abs(spot.getX() - 20) + Math.abs(spot.getZ() - 20));
    }

    @Test
    public void aHangingBlockBringsItsMobUnderIt() {
        room();
        set(25, 70, 25, Room.BLOCKED);
        set(25, 71, 25, Room.BLOCKED);
        assertEquals(new IrisPosition(25, 64, 25), MarkerSpot.find(new IrisPosition(25, 70, 25), 320, this::at));
    }

    @Test
    public void whatDoesNotFallLiesOnTheSeatOfABlock() {
        assertEquals("stairs", 0.5, MarkerSpot.surface(DoubleStream.of(1, 0.5)), 0);
        assertEquals("a carpet", 0.0625, MarkerSpot.surface(DoubleStream.of(0.0625)), 0);
        assertEquals("a torch", 0, MarkerSpot.surface(DoubleStream.empty()), 0);
    }

    private void room() {
        for (int x = 0; x < 48; x++) {
            for (int z = 0; z < 48; z++) {
                set(x, 64, z, Room.BLOCKED);
            }
        }
        set(20, 65, 20, Room.BLOCKED);
    }

    private IrisPosition find() {
        return MarkerSpot.find(BED, 320, this::at);
    }

    private Room at(IrisPosition position) {
        return blocks.getOrDefault(position, Room.DRY);
    }

    private void set(int x, int y, int z, Room room) {
        blocks.put(new IrisPosition(x, y, z), room);
    }
}
