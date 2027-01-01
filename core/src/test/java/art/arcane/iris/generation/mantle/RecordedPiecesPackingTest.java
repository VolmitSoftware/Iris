package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.cache.CacheKey;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.Before;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Recorded pieces give back every write as it came in, before and after they are trimmed. */
public class RecordedPiecesPackingTest {
    private static final int HIGHEST = (1 << 19) - 1;
    private static final int[] HEIGHTS = {1, 2, 150, 384, 2048, 1 << 14, HIGHEST + 1};
    private static final int[][] CHUNKS = {{-1, 0}, {0, -1}, {Integer.MIN_VALUE >> 4, Integer.MAX_VALUE >> 4}};
    private static final int[][] AROUND = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {16, 0, 0}, {0, 0, -16}};
    private static final NativeBlockState DRAINED = new KeyedBlockState("minecraft:water");

    private final NativeBlockState air = mock(NativeBlockState.class, withSettings().stubOnly());

    @Before
    public void setUp() {
        when(air.isAir()).thenReturn(true);
    }

    @Test
    public void trimmingAndAddingMoreKeepsEveryWrite() {
        for (int seed = 0; seed < 42; seed++) {
            Random random = new Random(seed);
            int heights = HEIGHTS[seed % HEIGHTS.length];
            int bottom = random.nextInt(HIGHEST + 2 - heights);
            Object[] palette = palette(random, 1 + random.nextInt(400));
            Recording recording = new Recording();
            for (int round = 0; round < 3; round++) {
                recording.fill(random, random.nextInt(1, 300), bottom, heights, palette);
                recording.checkWrites();
                if (round == 2 && (seed & 1) == 0) {
                    recording.checkMeets();
                }
                recording.pieces.trimmed();
                recording.checkWrites();
                long bytes = recording.pieces.heapBytes();
                recording.pieces.trimmed();
                recording.checkWrites();
                assertEquals(bytes, recording.pieces.heapBytes());
            }
            recording.checkMeets();
        }
    }

    @Test
    public void aSecondListStaysOnlyWhenHeightAndValueDoNotFitInOne() {
        int[][] heightsValuesLists = {{1, 1, 1}, {1, 4096, 1}, {1024, 1024, 1}, {1024, 1025, 2}, {1025, 512, 1}, {1025, 513, 2},
                {HIGHEST + 1, 2, 1}, {HIGHEST + 1, 3, 2}};
        for (int[] sizes : heightsValuesLists) {
            int heights = sizes[0];
            int count = sizes[1];
            Recording recording = new Recording();
            for (int index = 0; index < count; index++) {
                recording.add(-1, index == 0 ? 0 : heights - 1, -16, new KeyedBlockState("minecraft:stone"), RecordedPieces.FREE * (index & 15));
            }
            assertEquals(heapBytes(heights, count, 2), recording.pieces.heapBytes());

            recording.pieces.trimmed();

            assertEquals(heights + " heights, " + count + " values", heapBytes(heights, count, sizes[2]), recording.pieces.heapBytes());
            recording.checkWrites();
            recording.checkMeets();
        }
    }

    @Test
    public void heightsOutOfRangeLeaveNoTrace() {
        Recording recording = new Recording();
        recording.add(0, 5, 0, air, 0);
        long bytes = recording.pieces.trimmed().heapBytes();

        for (int y : new int[]{-1, HIGHEST + 1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            recording.add(0, y, 0, "town/chest@1", 0);
            recording.add(16, y, 0, "town/chest@1", 0);
        }

        assertEquals(bytes, recording.pieces.heapBytes());
        recording.checkWrites();
    }

    @Test
    public void manyThreadsReadTheSamePieces() throws Exception {
        for (int heights : new int[]{150, HIGHEST + 1}) {
            Random random = new Random(heights);
            Recording recording = new Recording();
            recording.fill(random, 600, 0, heights, palette(random, 300));
            recording.pieces.trimmed();
            CountDownLatch start = new CountDownLatch(1);
            try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
                List<Future<?>> readers = new ArrayList<>();
                for (int reader = 0; reader < 8; reader++) {
                    readers.add(executor.submit(() -> {
                        start.await();
                        recording.checkMeets();
                        recording.checkWrites();
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> reader : readers) {
                    reader.get(60, TimeUnit.SECONDS);
                }
            }
        }
    }

    private static long heapBytes(int heights, int values, int lists) {
        return HeapBytes.list(values) + lists * (HeapBytes.object(HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.ints(values)) + 32L * heights;
    }

    /** Blocks, air, tiles and markers, some of the markers equal to another one. */
    private Object[] palette(Random random, int size) {
        Object[] palette = new Object[size];
        for (int index = 0; index < size; index++) {
            palette[index] = switch (random.nextInt(8)) {
                case 0 -> air;
                case 1 -> new TileWrapper(new TileData("minecraft:chest", new KMap<>()));
                case 2, 3 -> "town/chest@" + random.nextInt(size);
                default -> new KeyedBlockState("minecraft:stone");
            };
        }
        return palette;
    }

    private static void assertCalls(List<Call> expected, List<Call> actual) {
        assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            Call wanted = expected.get(index);
            Call got = actual.get(index);
            assertEquals(wanted.name(), got.name());
            assertEquals(wanted.arguments().length, got.arguments().length);
            for (int argument = 0; argument < wanted.arguments().length; argument++) {
                Object value = wanted.arguments()[argument];
                if (value instanceof Integer || value instanceof Boolean) {
                    assertEquals(value, got.arguments()[argument]);
                } else {
                    assertSame(value, got.arguments()[argument]);
                }
            }
        }
    }

    private record Cell(int x, int y, int z) {
    }

    private record Write(Cell cell, Object value, int flags) {
        private boolean has(int flag) {
            return (flags & flag) != 0;
        }
    }

    private record Call(String name, Object[] arguments) {
    }

    /** The pieces beside a plain list of what went into them. */
    private static final class Recording {
        private final RecordedPieces pieces = new RecordedPieces();
        private final List<Write> writes = new ArrayList<>();
        private final Map<String, String> markers = new HashMap<>();

        private void fill(Random random, int count, int bottom, int heights, Object[] palette) {
            for (int index = 0; index < count; index++) {
                int[] chunk = CHUNKS[random.nextInt(CHUNKS.length)];
                add(chunk[0] << 4 | random.nextInt(16), bottom + random.nextInt(heights), chunk[1] << 4 | random.nextInt(16),
                        palette[random.nextInt(palette.length)], RecordedPieces.FREE * random.nextInt(16));
            }
        }

        private void add(int x, int y, int z, Object value, int flags) {
            pieces.add(x, y, z, value, flags);
            if (y >= 0 && y <= HIGHEST) {
                // The first of equal markers stands for all of them.
                Object kept = value instanceof String marker ? markers.computeIfAbsent(marker, same -> same) : value;
                writes.add(new Write(new Cell(x, y, z), kept, flags));
            }
        }

        private void checkWrites() {
            Set<Long> chunks = new HashSet<>();
            for (Write write : writes) {
                chunks.add(CacheKey.key(write.cell().x() >> 4, write.cell().z() >> 4));
            }
            assertEquals(chunks, pieces.chunks());
            chunks.add(CacheKey.key(7, 7));
            for (long chunk : chunks) {
                int chunkX = CacheKey.keyX(chunk);
                int chunkZ = CacheKey.keyZ(chunk);
                Log expected = new Log();
                replay(expected, chunkX, chunkZ);
                Log actual = new Log();
                pieces.write(actual.writer, chunkX, chunkZ, actual::placed);
                assertCalls(expected.calls, actual.calls);
            }
        }

        private void replay(Log log, int chunkX, int chunkZ) {
            boolean stands = false;
            for (Write write : writes) {
                int x = write.cell().x();
                int y = write.cell().y();
                int z = write.cell().z();
                if (x >> 4 != chunkX || z >> 4 != chunkZ) {
                    continue;
                }
                if (!(write.value() instanceof NativeBlockState state)) {
                    if (stands) {
                        log.writer.setData(x, y, z, write.value());
                    }
                    continue;
                }
                stands = (!write.has(RecordedPieces.FREE) || log.writer.isFree(x, y, z, write.has(RecordedPieces.ENTERS)))
                        && (!write.has(RecordedPieces.YIELDS) || !log.writer.isSolid(x, y, z));
                if (stands) {
                    NativeBlockState block = write.has(RecordedPieces.EMPTIED) ? log.writer.emptied(x, y, z) : state;
                    log.writer.set(x, y, z, block);
                    log.placed(x, y, z, block);
                }
            }
        }

        private void checkMeets() {
            Set<Cell> solid = new HashSet<>();
            for (Write write : writes) {
                if (write.value() instanceof NativeBlockState state && !state.isAir()) {
                    solid.add(write.cell());
                }
            }
            for (Write write : writes) {
                for (int[] step : AROUND) {
                    Cell cell = new Cell(write.cell().x() + step[0], write.cell().y() + step[1], write.cell().z() + step[2]);
                    assertEquals(cell.toString(), solid.contains(cell), pieces.meets(cell.x(), cell.y(), cell.z()));
                }
            }
        }
    }

    /** What the writer is asked and told, and what the caller hears of, in order. */
    private static final class Log {
        private final List<Call> calls = new ArrayList<>();
        private final MantleWriter writer = mock(MantleWriter.class, withSettings().stubOnly().defaultAnswer(this::answer));

        private void placed(int x, int y, int z, NativeBlockState state) {
            calls.add(new Call("placed", new Object[]{x, y, z, state}));
        }

        private Object answer(InvocationOnMock call) throws Throwable {
            String name = call.getMethod().getName();
            if (!Set.of("isFree", "isSolid", "emptied", "set", "setData").contains(name)) {
                return RETURNS_DEFAULTS.answer(call);
            }
            Object[] arguments = call.getArguments();
            calls.add(new Call(name, arguments));
            int place = (int) arguments[0] * 31 + (int) arguments[1] * 7 + (int) arguments[2];
            return switch (name) {
                case "isFree" -> Boolean.valueOf((place & 3) != 0);
                case "isSolid" -> Boolean.valueOf((place & 12) == 0);
                case "emptied" -> DRAINED;
                default -> null;
            };
        }
    }
}
