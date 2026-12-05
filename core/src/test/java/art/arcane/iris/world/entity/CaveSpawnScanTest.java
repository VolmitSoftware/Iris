package art.arcane.iris.world.entity;

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CaveSpawnScanTest {
    @Test
    public void theSameSeedFindsTheSameSpotInsideTheChunkBelowTheFloor() {
        CaveSpawnScan.Columns caveAtTwenty = columns(-64, 320, 70, 20);

        IrisPosition first = CaveSpawnScan.find(2, -1, new RNG(88771L), caveAtTwenty);

        assertEquals(first, CaveSpawnScan.find(2, -1, new RNG(88771L), caveAtTwenty));
        assertEquals(20, first.getY());
        assertTrue(first.getX() > 32 && first.getX() < 48);
        assertTrue(first.getZ() > -16 && first.getZ() < 0);
    }

    @Test
    public void aColumnWithNoRoomBelowTheFloorFindsNothing() {
        assertNull(CaveSpawnScan.find(0, 0, new RNG(1L), columns(-64, 320, -63, -63)));
    }

    private static CaveSpawnScan.Columns columns(int minHeight, int maxHeight, int floor, int caveY) {
        return new CaveSpawnScan.Columns() {
            @Override
            public int minHeight() {
                return minHeight;
            }

            @Override
            public int maxHeight() {
                return maxHeight;
            }

            @Override
            public int floorHeight(int x, int z) {
                return floor;
            }

            @Override
            public boolean fits(int x, int y, int z) {
                return y == caveY;
            }
        };
    }
}
