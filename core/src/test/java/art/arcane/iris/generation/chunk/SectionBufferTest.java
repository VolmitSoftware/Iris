package art.arcane.iris.generation.chunk;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class SectionBufferTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private NativeBlockState air;

    @Before
    public void bindPlatform() {
        air = mock(NativeBlockState.class);
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.block(anyString())).thenReturn(air);
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.bind(platform);
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    @Test
    public void columnTopTracksTheHighestStoredValueAndIgnoresNulls() {
        SectionBuffer buffer = new SectionBuffer(64);
        NativeBlockState stone = mock(NativeBlockState.class);

        assertEquals(-1, buffer.highestStoredY(3, 7));
        buffer.setRaw(3, 40, 7, null);
        assertEquals(-1, buffer.highestStoredY(3, 7));
        buffer.setRaw(3, 12, 7, stone);
        buffer.setRaw(3, 30, 7, stone);
        buffer.setRaw(3, 5, 7, stone);

        assertEquals(30, buffer.highestStoredY(3, 7));
        assertEquals(-1, buffer.highestStoredY(7, 3));
        assertSame(stone, buffer.getStoredRaw(3, 30, 7));
        assertNull(buffer.getStoredRaw(3, 31, 7));
        assertEquals(30, ColumnExtent.highestStoredY(new ColumnExtentListeningHunk<>(buffer, (x, y, z, state) -> {
        }), 3, 7));
    }

    @Test
    public void unwrittenAndOutOfRangeCellsReadAsAir() {
        SectionBuffer buffer = new SectionBuffer(48);
        NativeBlockState stone = mock(NativeBlockState.class);
        buffer.setRaw(2, 20, 9, stone);

        assertSame(air, buffer.getRaw(2, 21, 9));
        assertSame(air, buffer.getRaw(2, 3, 9));
        assertSame(air, buffer.getRaw(2, -1, 9));
        assertSame(air, buffer.getRaw(2, 48, 9));
        assertSame(stone, buffer.getRaw(2, 20, 9));
        assertNull(buffer.getStoredRaw(2, 21, 9));
        assertNull(buffer.getStoredRaw(2, 3, 9));
    }

    @Test
    public void classificationTracksPaletteGrowthAndColumnChangesThroughListener() {
        SectionBuffer buffer = new SectionBuffer(73);
        Hunk<NativeBlockState> wrapped = new ColumnExtentListeningHunk<>(buffer, (x, y, z, block) -> {});
        SectionBuffer.ColumnFlags reader = new SectionBuffer.ColumnFlags(wrapped, block -> block == air ? 0 : block.isSolid() ? 1 : 2);
        byte[] actual = new byte[64];
        byte[] expected = new byte[64];
        for (int r = 0; r < 95; r++) {
            NativeBlockState added = mock(NativeBlockState.class);
            when(added.isSolid()).thenReturn((r & 1) == 0);
            wrapped.setRaw(3, r % 73, 9, added);
            int from = r % 12 - 1;
            reader.read(3, 9, from, from + 63, actual);
            for (int i = 0; i < expected.length; i++) {
                NativeBlockState state = wrapped.getRaw(3, from + i, 9);
                expected[i] = (byte) (state == air ? 0 : state.isSolid() ? 1 : 2);
            }
            assertArrayEquals(expected, actual);
            long mask = 0;
            for (int i = 0; i < expected.length; i++) {
                mask |= (expected[i] & 1L) << i;
            }
            assertEquals(mask, reader.readMask(3, 9, from, from + 63));
        }
    }

    @Test
    public void packedFlagsHandleAirGapsPartialSectionsAndTheSignBit() {
        SectionBuffer buffer = new SectionBuffer(73);
        NativeBlockState stone = mock(NativeBlockState.class);
        buffer.fillColumnRun(3, 7, 10, 15, stone);
        buffer.fillColumnRun(3, 7, 48, 72, stone);
        SectionBuffer.ColumnFlags reader = new SectionBuffer.ColumnFlags(buffer, block -> block == air ? 3 : 2);
        for (int from = -5; from < 80; from++) {
            long expected = 0;
            for (int row = 0; row < 64; row++) {
                if (buffer.getRaw(3, from + row, 7) == air) {
                    expected |= 1L << row;
                }
                assertEquals(expected, reader.readMask(3, 7, from, from + row));
            }
        }
        buffer.setRaw(3, 72, 7, air);
        assertEquals(Long.MIN_VALUE, reader.readMask(3, 7, 9, 72) & (-1L << 39));
    }

    @Test
    public void paletteKeepsEveryDistinctInstance() {
        SectionBuffer buffer = new SectionBuffer(32);
        NativeBlockState first = mock(NativeBlockState.class);
        NativeBlockState second = mock(NativeBlockState.class);
        when(first.matches(second)).thenReturn(true);
        when(second.matches(first)).thenReturn(true);

        buffer.setRaw(0, 0, 0, first);
        buffer.setRaw(1, 0, 0, second);
        buffer.setRaw(2, 0, 0, first);

        assertSame(first, buffer.getRaw(0, 0, 0));
        assertSame(second, buffer.getRaw(1, 0, 0));
        assertSame(first, buffer.getRaw(2, 0, 0));
        assertEquals(buffer.paletteId(first), buffer.paletteId(first));
        assertNotEquals(buffer.paletteId(first), buffer.paletteId(second));
        assertEquals(0, buffer.paletteId(null));
        NativeBlockState[] palette = buffer.palette();
        assertEquals(3, palette.length);
        assertNull(palette[0]);
        assertSame(first, palette[buffer.paletteId(first)]);
        assertSame(second, palette[buffer.paletteId(second)]);
    }

    @Test
    public void sectionsUseTheYzxLayoutAndStayUnallocatedUntilWritten() {
        SectionBuffer buffer = new SectionBuffer(64);
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        buffer.setRaw(5, 37, 11, stone);
        buffer.setRaw(15, 47, 15, dirt);

        assertEquals(4, buffer.sectionCount());
        assertNull(buffer.section(0));
        assertNull(buffer.section(1));
        assertNull(buffer.section(3));
        short[] section = buffer.section(2);
        assertEquals(4096, section.length);
        assertEquals(buffer.paletteId(stone), section[(5 << 8) | (11 << 4) | 5]);
        assertEquals(buffer.paletteId(dirt), section[(15 << 8) | (15 << 4) | 15]);
        int written = 0;
        for (short id : section) {
            written += id == 0 ? 0 : 1;
        }
        assertEquals(2, written);
    }

    @Test
    public void columnRunsMatchRepeatedSingleWrites() {
        Random random = new Random(41L);
        List<NativeBlockState> pool = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            pool.add(mock(NativeBlockState.class));
        }
        pool.add(null);
        for (int trial = 0; trial < 40; trial++) {
            int height = 16 * (1 + random.nextInt(12));
            SectionBuffer runs = new SectionBuffer(height);
            SectionBuffer cells = new SectionBuffer(height);
            for (int write = 0; write < 300; write++) {
                int x = random.nextInt(16);
                int z = random.nextInt(16);
                int from = random.nextInt(height);
                int to = Math.min(height - 1, from + random.nextInt(70));
                NativeBlockState state = pool.get(random.nextInt(pool.size()));
                switch (random.nextInt(3)) {
                    case 0 -> runs.fillColumnRun(x, z, from, to, state);
                    case 1 -> runs.fillColumnRun(x, z, from, to, runs.paletteId(state));
                    default -> ColumnRunHunk.fillColumnRun(runs, x, z, from, to, state);
                }
                for (int y = to; y >= from; y--) {
                    cells.setRaw(x, y, z, state);
                }
            }
            assertSameContents(cells, runs);
        }
    }

    @Test
    public void runsWithAnEmptyRangeOrNoStateWriteNothing() {
        SectionBuffer buffer = new SectionBuffer(32);
        NativeBlockState stone = mock(NativeBlockState.class);
        buffer.fillColumnRun(1, 1, 10, 9, stone);
        buffer.fillColumnRun(1, 1, 3, 9, (NativeBlockState) null);
        buffer.fillColumnRun(1, 1, 3, 9, 0);

        assertEquals(-1, buffer.highestStoredY(1, 1));
        assertNull(buffer.section(0));
        assertEquals(1, buffer.palette().length);
    }

    @Test
    public void concurrentWritersNeverLoseTheColumnMaximum() throws InterruptedException {
        for (int trial = 0; trial < 20; trial++) {
            SectionBuffer buffer = new SectionBuffer(768);
            NativeBlockState stone = mock(NativeBlockState.class);
            int threads = 8;
            runConcurrently(threads, thread -> {
                for (int y = thread; y < 768; y += threads) {
                    buffer.setRaw(9, y, 4, stone);
                }
            });
            assertEquals(767, buffer.highestStoredY(9, 4));
        }
    }

    @Test
    public void concurrentPaletteGrowthKeepsOneIdPerInstance() throws InterruptedException {
        int threads = 8;
        int statesPerThread = 300;
        NativeBlockState[][] states = new NativeBlockState[threads][statesPerThread];
        NativeBlockState[] shared = new NativeBlockState[40];
        for (int index = 0; index < shared.length; index++) {
            shared[index] = mock(NativeBlockState.class);
        }
        for (int thread = 0; thread < threads; thread++) {
            for (int index = 0; index < statesPerThread; index++) {
                states[thread][index] = mock(NativeBlockState.class);
            }
        }
        for (int trial = 0; trial < 10; trial++) {
            SectionBuffer buffer = new SectionBuffer(384);
            runConcurrently(threads, thread -> {
                for (int index = 0; index < statesPerThread; index++) {
                    int x = thread * 2 + (index & 1);
                    int z = (index >> 1) & 15;
                    int y = index;
                    buffer.setRaw(x, y, z, states[thread][index]);
                    buffer.setRaw(x, y + 1, z, shared[index % shared.length]);
                }
            });
            for (int thread = 0; thread < threads; thread++) {
                for (int index = 0; index < statesPerThread; index++) {
                    int x = thread * 2 + (index & 1);
                    int z = (index >> 1) & 15;
                    assertSame(states[thread][index], buffer.getStoredRaw(x, index, z));
                    assertSame(shared[index % shared.length], buffer.getRaw(x, index + 1, z));
                }
            }
            assertEquals(1 + threads * statesPerThread + shared.length, buffer.palette().length);
            for (NativeBlockState state : shared) {
                assertSame(state, buffer.palette()[buffer.paletteId(state)]);
            }
        }
    }

    @Test
    public void listeningHunksForwardRunsInTopDownOrder() {
        SectionBuffer buffer = new SectionBuffer(32);
        NativeBlockState stone = mock(NativeBlockState.class);
        List<Integer> heard = new ArrayList<>();
        ColumnExtentListeningHunk<NativeBlockState> listening = new ColumnExtentListeningHunk<>(buffer,
                (x, y, z, state) -> heard.add(y));

        ColumnRunHunk.fillColumnRun(listening, 4, 6, 10, 13, stone);

        assertEquals(List.of(13, 12, 11, 10), heard);
        for (int y = 10; y <= 13; y++) {
            assertSame(stone, buffer.getStoredRaw(4, y, 6));
        }
        assertNull(buffer.getStoredRaw(4, 9, 6));
        assertEquals(13, buffer.highestStoredY(4, 6));
    }

    @Test
    public void plainHunksReceiveRunsAsTopDownSingleWrites() {
        Hunk<NativeBlockState> array = Hunk.newArrayHunk(16, 32, 16);
        NativeBlockState stone = mock(NativeBlockState.class);
        array.setRaw(2, 5, 2, stone);
        List<Integer> order = new ArrayList<>();
        Hunk<NativeBlockState> recording = new ColumnExtentListeningHunk<>(array, (x, y, z, state) -> order.add(y));

        ColumnRunHunk.fillColumnRun(Hunk.newArrayHunk(16, 32, 16), 0, 0, 0, 3, stone);
        ColumnRunHunk.fillColumnRun(array, 2, 2, 4, 6, null);
        ColumnRunHunk.fillColumnRun(recording, 1, 1, 7, 9, stone);

        assertNull(array.getRaw(2, 5, 2));
        assertSame(stone, array.getRaw(1, 8, 1));
        assertEquals(List.of(9, 8, 7), order);
    }

    @Test
    public void columnReadsMatchSingleReadsAcrossEmptySectionsAndBufferEdges() {
        SectionBuffer buffer = new SectionBuffer(40);
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        buffer.setRaw(3, 2, 9, stone);
        buffer.setRaw(3, 33, 9, dirt);
        buffer.setRaw(3, 39, 9, stone);
        ColumnExtentListeningHunk<NativeBlockState> listening = new ColumnExtentListeningHunk<>(buffer, (x, y, z, state) -> {
        });
        NativeBlockState[] column = new NativeBlockState[52];

        ColumnReadHunk.readColumn(listening, 3, 9, -3, 44, column, 4);

        for (int y = -3; y <= 44; y++) {
            assertSame("y=" + y, buffer.getRaw(3, y, 9), column[4 + y + 3]);
        }
        assertNull(column[0]);
        assertSame(dirt, column[4 + 33 + 3]);
    }

    @Test
    public void plainHunksAnswerColumnReadsWithSingleReads() {
        Hunk<NativeBlockState> array = Hunk.newArrayHunk(16, 32, 16);
        NativeBlockState stone = mock(NativeBlockState.class);
        array.setRaw(5, 7, 1, stone);
        NativeBlockState[] column = new NativeBlockState[10];

        ColumnReadHunk.readColumn(array, 5, 1, 6, 8, column, 2);

        assertNull(column[2]);
        assertSame(stone, column[3]);
        assertNull(column[4]);
        assertNull(column[5]);
    }

    @Test
    public void releasedSectionArraysComeBackEmpty() {
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        short[] previous = null;
        int reused = 0;
        for (int round = 0; round < 64; round++) {
            SectionBuffer buffer = SectionBuffer.borrow(48);
            for (int index = 0; index < buffer.sectionCount(); index++) {
                assertNull(buffer.section(index));
            }
            assertEquals(-1, buffer.highestStoredY(6, 3));
            assertEquals(1, buffer.palette().length);

            buffer.setRaw(6, 16 + (round & 15), 3, stone);
            short[] section = buffer.section(1);
            short[] expected = new short[4096];
            expected[((round & 15) << 8) | (3 << 4) | 6] = 1;
            assertArrayEquals(expected, section);
            assertNull(buffer.section(0));
            assertNull(buffer.section(2));
            if (section == previous) {
                reused++;
            }
            previous = section;

            fill(buffer, dirt);
            buffer.release();
        }
        // The collector may take idle arrays at any moment, though not in every round.
        assertTrue(reused > 0);
    }

    @Test
    public void aReleasedBufferNoLongerReachesItsArrays() {
        NativeBlockState stone = mock(NativeBlockState.class);
        SectionBuffer buffer = SectionBuffer.borrow(32);
        buffer.setRaw(1, 1, 1, stone);
        short[] given = buffer.section(0);
        short[] before = given.clone();
        buffer.release();

        assertNull(buffer.getStoredRaw(1, 1, 1));
        buffer.setRaw(2, 2, 2, stone);
        buffer.setRaw(2, 20, 2, stone);
        short[] own = buffer.section(0);
        assertNotSame(given, own);
        assertArrayEquals(before, given);

        buffer.release();
        assertSame(own, buffer.section(0));
        assertSame(stone, buffer.getStoredRaw(2, 2, 2));
    }

    @Test
    public void columnTopsStartOverAfterARelease() {
        NativeBlockState stone = mock(NativeBlockState.class);
        SectionBuffer buffer = SectionBuffer.borrow(64);
        buffer.setRaw(3, 60, 7, stone);
        buffer.fillColumnRun(8, 2, 10, 50, stone);
        buffer.release();
        assertEquals(-1, buffer.highestStoredY(3, 7));
        assertEquals(-1, buffer.highestStoredY(8, 2));

        buffer.setRaw(3, 5, 7, stone);
        assertEquals(5, buffer.highestStoredY(3, 7));
        assertEquals(-1, buffer.highestStoredY(8, 2));
    }

    @Test
    public void buffersInUseNeverShareSectionArrays() {
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        for (int round = 0; round < 32; round++) {
            SectionBuffer abandoned = SectionBuffer.borrow(64);
            fill(abandoned, stone);
            SectionBuffer next = SectionBuffer.borrow(64);
            fill(next, dirt);

            for (int index = 0; index < 4; index++) {
                assertNotSame(abandoned.section(index), next.section(index));
            }
            assertHoldsOnly(abandoned, stone);
            assertHoldsOnly(next, dirt);
            next.release();
            assertHoldsOnly(abandoned, stone);
        }
    }

    @Test
    public void ownBuffersKeepTheirBlocksWhenReleased() {
        NativeBlockState stone = mock(NativeBlockState.class);
        SectionBuffer buffer = new SectionBuffer(32);
        buffer.setRaw(4, 5, 6, stone);
        buffer.release();

        assertSame(stone, buffer.getStoredRaw(4, 5, 6));
    }

    @Test
    public void borrowedBuffersMatchFreshOnesAcrossHeights() {
        Random random = new Random(977L);
        List<NativeBlockState> pool = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            pool.add(mock(NativeBlockState.class));
        }
        pool.add(null);
        for (int trial = 0; trial < 120; trial++) {
            int height = 1 + random.nextInt(200);
            SectionBuffer fresh = new SectionBuffer(height);
            SectionBuffer borrowed = SectionBuffer.borrow(height);
            for (int write = 0; write < 120; write++) {
                int x = random.nextInt(16);
                int z = random.nextInt(16);
                int from = random.nextInt(height);
                int to = Math.min(height - 1, from + random.nextInt(40));
                NativeBlockState state = pool.get(random.nextInt(pool.size()));
                if (random.nextBoolean()) {
                    fresh.fillColumnRun(x, z, from, to, state);
                    borrowed.fillColumnRun(x, z, from, to, state);
                } else {
                    fresh.setRaw(x, from, z, state);
                    borrowed.setRaw(x, from, z, state);
                }
            }
            assertSameContents(fresh, borrowed);
            borrowed.release();
        }
    }

    @Test
    public void racingWritersOpenABorrowedSectionOnce() throws InterruptedException {
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        for (int trial = 0; trial < 20; trial++) {
            SectionBuffer buffer = SectionBuffer.borrow(768);
            runConcurrently(8, thread -> {
                for (int y = 0; y < 768; y++) {
                    buffer.setRaw(thread, y, y & 15, stone);
                }
            });
            for (int y = 0; y < 768; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        assertSame(x < 8 && z == (y & 15) ? stone : null, buffer.getStoredRaw(x, y, z));
                    }
                }
            }
            fill(buffer, dirt);
            buffer.release();
        }
    }

    @Test
    public void chunksOnManyThreadsNeverSeeEachOther() throws InterruptedException {
        int threads = 8;
        NativeBlockState[] states = new NativeBlockState[threads];
        for (int thread = 0; thread < threads; thread++) {
            states[thread] = mock(NativeBlockState.class);
        }
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runConcurrently(threads, thread -> {
            try {
                for (int round = 0; round < 200; round++) {
                    SectionBuffer buffer = SectionBuffer.borrow(64);
                    buffer.setRaw(round & 15, round & 63, thread, states[thread]);
                    short[] expected = new short[4096];
                    expected[((round & 15) << 8) | (thread << 4) | (round & 15)] = 1;
                    assertArrayEquals(expected, buffer.section((round & 63) >> 4));
                    fill(buffer, states[thread]);
                    assertHoldsOnly(buffer, states[thread]);
                    buffer.release();
                }
            } catch (Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        });
        if (failure.get() != null) {
            throw new AssertionError("A chunk saw blocks of another one", failure.get());
        }
    }

    private static void fill(SectionBuffer buffer, NativeBlockState state) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                buffer.fillColumnRun(x, z, 0, buffer.getHeight() - 1, state);
            }
        }
    }

    private static void assertHoldsOnly(SectionBuffer buffer, NativeBlockState state) {
        for (int y = 0; y < buffer.getHeight(); y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    assertSame(state, buffer.getStoredRaw(x, y, z));
                }
            }
        }
    }

    private static void assertSameContents(SectionBuffer expected, SectionBuffer actual) {
        assertEquals(expected.sectionCount(), actual.sectionCount());
        NativeBlockState[] expectedPalette = expected.palette();
        NativeBlockState[] actualPalette = actual.palette();
        for (int sectionIndex = 0; sectionIndex < expected.sectionCount(); sectionIndex++) {
            short[] expectedSection = expected.section(sectionIndex);
            short[] actualSection = actual.section(sectionIndex);
            if (expectedSection == null) {
                assertNull(actualSection);
                continue;
            }
            NativeBlockState[] expectedStates = new NativeBlockState[4096];
            NativeBlockState[] actualStates = new NativeBlockState[4096];
            for (int index = 0; index < 4096; index++) {
                expectedStates[index] = expectedPalette[expectedSection[index] & 0xFFFF];
                actualStates[index] = actualPalette[actualSection[index] & 0xFFFF];
            }
            assertArrayEquals(expectedStates, actualStates);
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(expected.highestStoredY(x, z), actual.highestStoredY(x, z));
            }
        }
        assertEquals(Arrays.stream(expectedPalette).filter(state -> state != null).distinct().count(),
                Arrays.stream(actualPalette).filter(state -> state != null).distinct().count());
    }

    private static void runConcurrently(int threads, ThreadTask task) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int thread = 0; thread < threads; thread++) {
            int index = thread;
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                task.run(index);
            });
            worker.start();
            workers.add(worker);
        }
        start.countDown();
        for (Thread worker : workers) {
            worker.join();
        }
    }

    @FunctionalInterface
    private interface ThreadTask {
        void run(int thread);
    }
}
