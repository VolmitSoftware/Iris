package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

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
        CaveSolids solids = new CaveSolids(CaveSolids.scan(codes, sections));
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
