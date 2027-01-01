package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class CaveSolidsTest {
    @Test
    public void unalignedReadsSpanUpToFiveSectionsIncludingMissingSections() {
        Random random = new Random(204);
        short[] codes = new short[65536];
        codes[65535] = 1;
        short[][] sections = new short[12][];
        for (int s = 0; s < sections.length; s++) {
            if (s % 5 == 2) continue;
            sections[s] = new short[4096];
            for (int i = 0; i < 4096; i++) {
                sections[s][i] = (short) (random.nextBoolean() ? -1 : 0);
            }
        }
        int[] rows = new int[sections.length * 256];
        Arrays.fill(rows, -1);
        CaveSolids.scan(codes, sections, rows);
        CaveSolids solids = new CaveSolids(rows);
        for (int trial = 0; trial < 20000; trial++) {
            int column = random.nextInt(256);
            int from = random.nextInt(192);
            int to = Math.min(191, from + random.nextInt(64));
            long expected = 0;
            for (int y = from; y <= to; y++) {
                short[] section = sections[y >> 4];
                if (section != null && section[(y & 15) * 256 + column] != 0) expected |= 1L << (y - from);
            }
            long range = -1L >>> (63 - (to - from));
            assertEquals(expected, solids.read(column & 15, column >> 4, from, to) & range);
        }
    }

    @Test
    public void placementsAndRunsStayVisibleAcrossColumnsAndAboveTheOriginalTop() {
        SectionBuffer buffer = new SectionBuffer(157);
        NativeBlockState rock = mock(NativeBlockState.class);
        NativeBlockState air = mock(NativeBlockState.class);
        doReturn(true).when(rock).isSolid();
        buffer.fillColumnRun(4, 12, 0, 64, rock);
        CaveSolids solids = CaveSolids.capture(buffer);
        SolidColumn column = new SolidColumn(buffer, solids);
        ColumnExtentListeningHunk<NativeBlockState> placement = new ColumnExtentListeningHunk<>(buffer, solids);
        column.begin(4, 12, 64, null);
        assertEquals(65, column.nextOpening(1));
        placement.setRaw(4, 63, 12, air);
        placement.setRaw(4, 64, 12, null);
        placement.fillColumnRun(12, 4, 125, 156, rock);
        placement.setRaw(12, 139, 4, air);
        column.changed(64);
        assertEquals(63, column.nextOpening(1));
        assertEquals(64, column.nextSolid(64));
        column.begin(12, 4, 156, null);
        assertEquals(139, column.nextOpening(1));
        assertEquals(140, column.nextSolid(140));
    }

    @Test
    public void rowsOfAnEarlierChunkNeverShowInALaterOne() {
        NativeBlockState rock = mock(NativeBlockState.class);
        doReturn(true).when(rock).isSolid();
        SectionBuffer full = new SectionBuffer(160);
        for (int column = 0; column < 256; column++) {
            full.fillColumnRun(column & 15, column >> 4, 0, 159, rock);
        }
        CaveSolids first = CaveSolids.capture(full);
        CaveSolids beside = CaveSolids.capture(new SectionBuffer(160));
        assertEquals(-1L, first.read(7, 9, 32, 95));
        assertEquals(0L, beside.read(7, 9, 32, 95));

        first.release();
        first.release();
        CaveSolids second = CaveSolids.capture(new SectionBuffer(160));
        CaveSolids third = CaveSolids.capture(new SectionBuffer(160));
        second.onWrite(7, 40, 9, rock);

        assertEquals(1L << 8, second.read(7, 9, 32, 95));
        assertEquals(0L, third.read(7, 9, 32, 95));
    }

    @Test
    public void aLowChunkAfterATallOneStillRefusesWritesAboveItsSections() {
        NativeBlockState rock = mock(NativeBlockState.class);
        doReturn(true).when(rock).isSolid();
        CaveSolids.capture(new SectionBuffer(320)).release();
        CaveSolids low = CaveSolids.capture(new SectionBuffer(64));

        low.onWrite(3, 63, 5, rock);

        assertThrows(ArrayIndexOutOfBoundsException.class, () -> low.onWrite(3, 64, 5, rock));
    }

    @Test
    public void columnsComeBackInOrderWithTheirPlaceAndHeights() {
        Random random = new Random(5_119);
        CaveWalls walls = new CaveWalls(null, null, null, null, 0, 0);
        List<String> added = new ArrayList<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int floor = 1;
                for (int cave = 0; cave < 20; cave++) {
                    int ceiling = floor + 2 + random.nextInt(200);
                    walls.addColumn(x, z, floor, ceiling);
                    added.add(x + ":" + z + ":" + floor + ":" + ceiling);
                    floor = ceiling + 2 + random.nextInt(4);
                }
            }
        }
        List<String> visited = new ArrayList<>();

        walls.forEachColumn((x, z, floor, ceiling) -> visited.add(x + ":" + z + ":" + floor + ":" + ceiling));

        assertEquals(added, visited);
    }

    @Test
    public void wallsOfAnEarlierChunkNeverShowInALaterOne() {
        BorderWalls border = mock(BorderWalls.class);
        CaveTerrainSnapshot terrain = mock(CaveTerrainSnapshot.class);
        CaveWalls first = new CaveWalls(null, terrain, null, border, -32, 48);
        for (int column = 0; column < 256; column++) {
            first.solid(column >> 4, column & 15).add(700);
            first.addColumn(column >> 4, column & 15, 30, 40);
        }
        first.block(0, 35, 4, WallSide.WEST);
        verify(border).block(WallSide.WEST, -33, 35, 52, 30, null);

        first.release();
        first.release();
        CaveWalls second = new CaveWalls(null, terrain, null, border, -32, 48);
        CaveWalls third = new CaveWalls(null, terrain, null, border, -32, 48);
        List<String> left = new ArrayList<>();
        second.forEachColumn((x, z, floor, ceiling) -> left.add(x + ":" + z));
        for (int column = 0; column < 256; column++) {
            assertTrue(second.solid(column >> 4, column & 15).isEmpty());
        }
        second.addColumn(0, 4, 50, 60);
        second.solid(4, 4).add(9);
        second.block(0, 55, 4, WallSide.WEST);

        assertEquals(List.of(), left);
        assertTrue(third.solid(4, 4).isEmpty());
        verify(border).block(WallSide.WEST, -33, 55, 52, 50, null);
    }

    @Test
    public void candidatesIncludeEveryInteriorNeighbourAndDeferAllBorders() {
        Random random = new Random(771);
        CaveWalls walls = new CaveWalls(null, null, null, null, 0, 0);
        for (int i = 0; i < 45000; i++) {
            walls.solid(random.nextInt(16), random.nextInt(16)).add(random.nextInt(1100));
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < 1152; y++) {
                    boolean wall = x == 0 || x == 15 || z == 0 || z == 15
                            || walls.solid(x - 1, z).contains(y) || walls.solid(x + 1, z).contains(y)
                            || walls.solid(x, z - 1).contains(y) || walls.solid(x, z + 1).contains(y);
                    assertEquals(wall, (walls.candidates(x, z, y >> 6) & (1L << y)) != 0);
                }
            }
        }
    }
}
