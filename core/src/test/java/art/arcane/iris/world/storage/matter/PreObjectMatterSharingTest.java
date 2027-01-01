package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class PreObjectMatterSharingTest {
    private static final int SECTION_VOLUME = 4096;
    private static final int COMBINATIONS = 16;

    @BeforeClass
    public static void setUpBukkit() {
        BukkitTestServer.install();
    }

    @Test
    public void nullCapturesShareOneCellPerCombination() {
        Set<PreObjectMatterCell> cells = new HashSet<>();
        for (int captures = 1; captures < COMBINATIONS; captures++) {
            PreObjectMatterCell cell = shared(captures, false);
            assertSame(cell, shared(captures, true));
            assertEquals(separate(captures), cell);
            assertEquals(separate(captures).hashCode(), cell.hashCode());
            assertTrue(cells.add(cell));
        }
    }

    @Test
    public void decodedNullCapturesAreTheSharedCells() throws IOException {
        PreObjectMatter matter = new PreObjectMatter();
        for (int captures = 1; captures < COMBINATIONS; captures++) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            matter.writeNode(separate(captures), new DataOutputStream(bytes));
            int flags = (captures & 1) | (captures & 2) << 1 | (captures & 4) << 2 | (captures & 8) << 3;
            assertArrayEquals(new byte[]{(byte) flags}, bytes.toByteArray());
            assertSame(shared(captures, false), matter.readNode(input(bytes.toByteArray())));
        }
    }

    @Test
    public void capturedValuesKeepTheirOwnReferences() {
        String firstOwner = new String("owner");
        String secondOwner = new String("owner");
        PreObjectMatterCell first = PreObjectMatterCell.block(null).captureString(firstOwner);
        PreObjectMatterCell second = PreObjectMatterCell.block(null).captureString(secondOwner);
        assertEquals(first, second);
        assertNotSame(first, second);
        assertSame(firstOwner, first.string());
        assertSame(secondOwner, second.string());

        NativeBlockState block = mock(NativeBlockState.class);
        MatterCavern cavern = new MatterCavern(true, "", (byte) 0);
        HydrologyCaveCell hydrology = new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "river");
        PreObjectMatterCell cell = PreObjectMatterCell.string(null)
                .captureHydrology(hydrology)
                .captureCavern(cavern)
                .captureBlock(block);
        assertSame(block, cell.original(NativeBlockState.class));
        assertSame(cavern, cell.original(MatterCavern.class));
        assertSame(hydrology, cell.original(HydrologyCaveCell.class));
        assertTrue(cell.captures(String.class));
        assertNull(cell.original(String.class));
    }

    @Test
    public void capturedNullIsKeptAndDiffersFromAnUncapturedValue() {
        PreObjectMatterCell cell = PreObjectMatterCell.block(null);
        assertSame(cell, cell.captureBlock(mock(NativeBlockState.class)));
        assertThrows(IllegalArgumentException.class, () -> cell.original(String.class));

        PreObjectMatter matter = new PreObjectMatter(16, 16, 16);
        matter.set(1, 2, 3, cell);
        assertSame(cell, matter.get(1, 2, 3));
        assertNull(matter.get(1, 2, 4));
        assertEquals(1, matter.getEntryCount());
    }

    @Test
    public void cellsWithoutCapturesAreStillRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> PreObjectMatterCell.of(false, null, false, null, false, null, false, null));
        assertThrows(IllegalArgumentException.class,
                () -> PreObjectMatterCell.of(true, null, false, "owner", false, null, false, null));
    }

    @Test
    public void sectionsShareTheirMapKeys() {
        PreObjectMatter first = new PreObjectMatter(16, 16, 16);
        PreObjectMatter second = new PreObjectMatter(16, 16, 16);
        for (int index = 0; index < SECTION_VOLUME; index++) {
            set(first, index, PreObjectMatterCell.block(null));
            set(second, index, PreObjectMatterCell.string(null));
        }
        assertEquals(SECTION_VOLUME, first.getEntryCount());
        assertEquals(SECTION_VOLUME, second.getEntryCount());

        Map<Integer, Integer> keys = new HashMap<>();
        for (Integer key : first.getData().keySet()) {
            keys.put(key, key);
        }
        for (Integer key : second.getData().keySet()) {
            assertSame(keys.get(key), key);
        }
        for (int index = 0; index < SECTION_VOLUME; index++) {
            assertTrue(keys.containsKey(index));
        }
    }

    @Test
    public void changesThroughTheMapAndTheSliceAreTheSame() {
        PreObjectMatter matter = new PreObjectMatter(16, 16, 16);
        Map<Integer, PreObjectMatterCell> data = matter.getData();
        int index = 9 << 8 | 7 << 4 | 5;
        PreObjectMatterCell cell = PreObjectMatterCell.block(null);
        PreObjectMatterCell other = PreObjectMatterCell.string("owner");

        data.put(index, cell);
        assertSame(cell, matter.get(5, 7, 9));
        matter.set(5, 7, 9, other);
        assertSame(other, data.get(index));
        assertEquals(1, data.size());
        data.remove(index);
        assertNull(matter.get(5, 7, 9));

        matter.set(5, 7, 9, other);
        matter.set(5, 7, 9, null);
        assertTrue(data.isEmpty());
        assertTrue(matter.isEmpty());

        matter.set(5, 7, 9, cell);
        matter.clear();
        assertNull(matter.get(5, 7, 9));
        assertTrue(data.isEmpty());
    }

    @Test
    public void positionsOutsideOneSectionKeepTheirOwnKeys() {
        PreObjectMatter matter = new PreObjectMatter(17, 18, 19);
        for (int x = 0; x < 17; x++) {
            for (int y = 0; y < 18; y++) {
                for (int z = 0; z < 19; z++) {
                    matter.set(x, y, z, PreObjectMatterCell.string(x + "," + y + "," + z));
                }
            }
        }
        assertEquals(17 * 18 * 19, matter.getEntryCount());
        int[] visited = new int[1];
        matter.iterateSync((Integer x, Integer y, Integer z, PreObjectMatterCell cell) -> {
            assertEquals(x + "," + y + "," + z, cell.string());
            assertSame(cell, matter.get(x, y, z));
            visited[0]++;
        });
        assertEquals(17 * 18 * 19, visited[0]);

        matter.set(16, 17, 18, null);
        assertNull(matter.get(16, 17, 18));
        assertEquals(17 * 18 * 19 - 1, matter.getEntryCount());

        PreObjectMatterCell cell = PreObjectMatterCell.block(null);
        matter.setRaw(-1, 0, 0, cell);
        assertSame(cell, matter.getRaw(-1, 0, 0));
        assertSame(cell, matter.getData().get(-1));
    }

    @Test
    public void sharedCellsWriteTheSameBytesAsSeparateCells() throws IOException {
        IrisMatterSupport.ensureRegistered();
        PreObjectMatter sharing = new PreObjectMatter(16, 16, 16);
        PreObjectMatter copying = new PreObjectMatter(16, 16, 16);
        for (int index = 0; index < SECTION_VOLUME; index += 7) {
            int captures = index % 15 + 1;
            set(sharing, index, shared(captures, false));
            set(copying, index, separate(captures));
        }
        sharing.set(1, 2, 3, PreObjectMatterCell.block(null).captureString("owner"));
        copying.set(1, 2, 3, new PreObjectMatterCell(true, null, true, "owner", false, null, false, null));

        byte[] bytes = written(sharing);
        assertArrayEquals(written(copying), bytes);

        DataInputStream input = input(bytes);
        input.readUTF();
        MatterSlice<PreObjectMatterCell> restored = new PreObjectMatter(16, 16, 16);
        restored.read(input);
        assertEquals(0, input.available());
        assertEquals(sharing.getEntryCount(), restored.getEntryCount());
        for (int index = 0; index < SECTION_VOLUME; index++) {
            PreObjectMatterCell expected = get(sharing, index);
            PreObjectMatterCell actual = restored.get(index & 15, index >> 4 & 15, index >> 8);
            assertEquals(expected, actual);
            if (expected != null && expected.string() == null) {
                assertSame(expected, actual);
            }
        }
    }

    @Test(timeout = 30_000L)
    public void threadsChangeTheirOwnPositions() throws Exception {
        PreObjectMatter matter = new PreObjectMatter(16, 16, 16);
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> work = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                int first = thread;
                work.add(pool.submit(() -> {
                    start.await();
                    for (int round = 0; round < 50; round++) {
                        for (int index = first; index < SECTION_VOLUME; index += threads) {
                            PreObjectMatterCell cell = shared((index + round) % 15 + 1, false);
                            set(matter, index, cell);
                            assertSame(cell, get(matter, index));
                            if ((round & 1) == 0) {
                                set(matter, index, null);
                                assertNull(get(matter, index));
                            }
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> part : work) {
                part.get();
            }
        }
        assertEquals(SECTION_VOLUME, matter.getEntryCount());
        for (int index = 0; index < SECTION_VOLUME; index++) {
            assertSame(shared((index + 49) % 15 + 1, false), get(matter, index));
        }
    }

    private static void set(PreObjectMatter matter, int index, PreObjectMatterCell cell) {
        matter.set(index & 15, index >> 4 & 15, index >> 8, cell);
    }

    private static PreObjectMatterCell get(PreObjectMatter matter, int index) {
        return matter.get(index & 15, index >> 4 & 15, index >> 8);
    }

    private static byte[] written(MatterSlice<PreObjectMatterCell> slice) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        slice.write(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    private static DataInputStream input(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static PreObjectMatterCell separate(int captures) {
        return new PreObjectMatterCell((captures & 1) != 0, null, (captures & 2) != 0, null,
                (captures & 4) != 0, null, (captures & 8) != 0, null);
    }

    private static PreObjectMatterCell shared(int captures, boolean reversed) {
        PreObjectMatterCell cell = null;
        for (int step = 0; step < 4; step++) {
            int type = reversed ? 3 - step : step;
            if ((captures & 1 << type) != 0) {
                cell = captureNull(cell, type);
            }
        }
        return cell;
    }

    private static PreObjectMatterCell captureNull(PreObjectMatterCell cell, int type) {
        return switch (type) {
            case 0 -> cell == null ? PreObjectMatterCell.block(null) : cell.captureBlock(null);
            case 1 -> cell == null ? PreObjectMatterCell.string(null) : cell.captureString(null);
            case 2 -> cell == null ? PreObjectMatterCell.cavern(null) : cell.captureCavern(null);
            default -> cell == null ? PreObjectMatterCell.hydrology(null) : cell.captureHydrology(null);
        };
    }
}
