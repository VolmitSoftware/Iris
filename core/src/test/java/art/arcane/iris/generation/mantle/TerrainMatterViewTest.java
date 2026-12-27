package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.iris.world.storage.matter.PreObjectMatterTest;
import art.arcane.volmlib.util.function.Consumer4;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

public class TerrainMatterViewTest {
    @BeforeClass
    public static void registerMatter() {
        PreObjectMatterTest.setUpBukkit();
        IrisMatterSupport.ensureRegistered();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mantleReadsPinOneChunkForJournalAndPublishedValue() {
        Mantle<Matter> mantle = mock(Mantle.class);
        Matter matter = new IrisMatter(16, 16, 16);
        matter.<String>slice(String.class).set(15, 3, 14, "content");
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class)
                .set(15, 3, 14, PreObjectMatterCell.string("terrain"));
        MantleChunk<Matter> pinned = chunk(matter);
        when(mantle.getWorldHeight()).thenReturn(16);
        when(mantle.useChunk(-1, -2)).thenReturn(pinned);

        assertEquals("terrain", TerrainMatterView.get(mantle, -1, 3, -18, String.class));

        verify(mantle).useChunk(-1, -2);
        verify(mantle, never()).getChunk(-1, -2);
        verify(pinned).release();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mantleReadFailureReleasesPinnedChunk() {
        Mantle<Matter> mantle = mock(Mantle.class);
        MantleChunk<Matter> pinned = mock(MantleChunk.class);
        when(mantle.getWorldHeight()).thenReturn(16);
        when(mantle.useChunk(0, 0)).thenReturn(pinned);
        doThrow(new IllegalStateException("read failure")).when(pinned).get(0);

        assertThrows(IllegalStateException.class, () -> TerrainMatterView.get(mantle, 0, 3, 0, String.class));

        verify(pinned).release();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void outsideWorldHeightDoesNotAcquireChunk() {
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getWorldHeight()).thenReturn(16);

        assertNull(TerrainMatterView.get(mantle, -1, -1, -18, String.class));
        assertNull(TerrainMatterView.get(mantle, -1, 16, -18, String.class));

        verify(mantle, never()).useChunk(-1, -2);
        verify(mantle, never()).getChunk(-1, -2);
    }

    @Test
    public void persistedJournalRestoresDeletedAndReplacedTerrainAndExcludesNewContent() throws IOException {
        Matter matter = new IrisMatter(16, 16, 16);
        MatterCavern natural = new MatterCavern(true, "iris:natural", (byte) 0);
        MatterCavern content = new MatterCavern(true, "iris:object", (byte) 0);
        matter.<MatterCavern>slice(MatterCavern.class).set(1, 3, 2, content);
        matter.<MatterCavern>slice(MatterCavern.class).set(2, 3, 2, content);
        matter.<MatterCavern>slice(MatterCavern.class).set(4, 3, 2, natural);
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(1, 3, 2, PreObjectMatterCell.cavern(null));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(2, 3, 2, PreObjectMatterCell.cavern(natural));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(3, 3, 2, PreObjectMatterCell.cavern(natural));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        matter.write(bytes);
        Matter restored = Matter.read(new ByteArrayInputStream(bytes.toByteArray()));
        MantleChunk<Matter> chunk = chunk(restored);
        Map<Integer, MatterCavern> values = new HashMap<>();
        TerrainMatterView.iterate(chunk, MatterCavern.class, (x, y, z, cavern) -> {
            assertEquals(3, y.intValue());
            assertEquals(2, z.intValue());
            assertNull(values.put(x, cavern));
        });

        assertEquals(Map.of(2, natural, 3, natural, 4, natural), values);
        assertNull(TerrainMatterView.get(chunk, 1, 3, 2, MatterCavern.class));
        assertEquals(natural, TerrainMatterView.get(chunk, 3, 3, 2, MatterCavern.class));
    }

    @Test
    public void markedCavernsAreTheOnesTheViewReadsBlockByBlock() {
        MatterCavern air = new MatterCavern(true, "", (byte) 0);
        MatterCavern lava = new MatterCavern(true, "", (byte) 2);
        for (int seed = 0; seed < 8; seed++) {
            Random random = new Random(seed);
            Matter matter = new IrisMatter(16, 16, 16);
            for (int position = 0; position < 4096; position++) {
                int roll = random.nextInt(24);
                if (roll < 14) {
                    matter.<MatterCavern>slice(MatterCavern.class).set(position & 15, position >> 4 & 15, position >> 8, roll < 9 ? air : lava);
                }
                if (seed > 2 && roll % 7 < 3) {
                    matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(position & 15, position >> 4 & 15, position >> 8,
                            roll % 7 == 0 ? PreObjectMatterCell.string("object") : PreObjectMatterCell.cavern(roll % 7 == 1 ? null : roll < 12 ? air : lava));
                }
            }
            MantleChunk<Matter> chunk = chunk(matter);
            long[] carved = new long[64];
            long[] molten = new long[64];

            TerrainMatterView.markCaverns(matter, (MatterCavern cavern) -> true, carved);
            TerrainMatterView.markCaverns(matter, MatterCavern::isLava, molten);

            for (int position = 0; position < 4096; position++) {
                MatterCavern cavern = TerrainMatterView.get(chunk, position & 15, position >> 4 & 15, position >> 8, MatterCavern.class);
                assertEquals(cavern != null, (carved[position >> 6] >>> position & 1L) != 0L);
                assertEquals(cavern != null && cavern.isLava(), (molten[position >> 6] >>> position & 1L) != 0L);
            }
        }
    }

    @Test
    public void journaledTypesReuseIteratedValuesAndKeepOriginalIdentityAndOrder() {
        assertJournalIteration(MatterCavern.class,
                new MatterCavern(true, "iris:natural", (byte) 0),
                new MatterCavern(true, "iris:object", (byte) 0), PreObjectMatterCell::cavern);
        assertJournalIteration(String.class, "iris:natural", "iris:object", PreObjectMatterCell::string);
        assertJournalIteration(HydrologyCaveCell.class,
                new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, "water"),
                new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "water"), PreObjectMatterCell::hydrology);
        assertJournalIteration(NativeBlockState.class,
                mock(NativeBlockState.class), mock(NativeBlockState.class), PreObjectMatterCell::block);
    }

    @Test
    public void callbackFailuresEscapeOutsideTheChunkLock() {
        Matter matter = new IrisMatter(16, 16, 16);
        MatterCavern original = new MatterCavern(true, "iris:natural", (byte) 0);
        matter.<MatterCavern>slice(MatterCavern.class).set(1, 3, 2, original);
        MantleChunk<Matter> chunk = chunk(matter);
        IllegalStateException failure = new IllegalStateException("terrain callback");

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> TerrainMatterView.iterate(chunk, MatterCavern.class, (x, y, z, value) -> {
                    assertFalse(Thread.holdsLock(chunk));
                    assertSame(original, value);
                    throw failure;
                })));
        List<MatterCavern> recovered = new ArrayList<>();
        TerrainMatterView.iterate(chunk, MatterCavern.class, (x, y, z, value) -> recovered.add(value));
        assertEquals(List.of(original), recovered);
    }

    @Test
    public void firstPassDoesNotReadTheSuppliedRawValuesAgain() {
        Matter matter = new IrisMatter(16, 16, 16);
        MatterCavern original = new MatterCavern(true, "iris:natural", (byte) 0);
        matter.<MatterCavern>slice(MatterCavern.class).set(1, 3, 2, original);
        matter.<MatterCavern>slice(MatterCavern.class).set(4, 3, 2, original);
        MantleChunk<Matter> chunk = chunk(matter);
        List<MatterCavern> values = new ArrayList<>();

        TerrainMatterView.iterate(chunk, MatterCavern.class, (x, y, z, value) -> values.add(value));

        assertEquals(List.of(original, original), values);
        verify(chunk, times(2)).get(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void unjournaledTypesKeepTheDirectIteratorPath() {
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        Consumer4<Integer, Integer, Integer, Integer> consumer = (x, y, z, value) -> {
            assertFalse(Thread.holdsLock(chunk));
            assertEquals(7, value.intValue());
        };
        doAnswer(invocation -> {
            Consumer4<Integer, Integer, Integer, Integer> supplied = invocation.getArgument(1);
            assertSame(consumer, supplied);
            supplied.accept(1, 3, 2, 7);
            return null;
        }).when(chunk).iterate(Integer.class, consumer);

        TerrainMatterView.iterate(chunk, Integer.class, consumer);

        verify(chunk).iterate(Integer.class, consumer);
        verifyNoMoreInteractions(chunk);
    }

    private static <T> void assertJournalIteration(Class<T> type, T original, T content,
                                                   Function<T, PreObjectMatterCell> capture) {
        Matter matter = new IrisMatter(16, 16, 16);
        matter.<T>slice(type).set(1, 3, 2, content);
        matter.<T>slice(type).set(2, 3, 2, content);
        matter.<T>slice(type).set(4, 3, 2, original);
        matter.<T>slice(type).set(5, 3, 2, content);
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(1, 3, 2, capture.apply(null));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(2, 3, 2, capture.apply(original));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(3, 3, 2, capture.apply(original));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(5, 3, 2,
                type == String.class ? PreObjectMatterCell.cavern(null) : PreObjectMatterCell.string(null));
        matter.<PreObjectMatterCell>slice(PreObjectMatterCell.class).set(6, 3, 2, capture.apply(null));
        MantleChunk<Matter> chunk = chunk(matter);
        List<Integer> positions = new ArrayList<>();
        List<T> values = new ArrayList<>();

        TerrainMatterView.iterate(chunk, type, (x, y, z, value) -> {
            assertFalse(Thread.holdsLock(chunk));
            assertEquals(3, y.intValue());
            assertEquals(2, z.intValue());
            positions.add(x);
            values.add(value);
            matter.<T>slice(type).set(4, 3, 2, content);
        });

        assertEquals(List.of(2, 4, 5, 3), positions);
        assertSame(original, values.get(0));
        assertSame(original, values.get(1));
        assertSame(content, values.get(2));
        assertSame(original, values.get(3));
    }

    @SuppressWarnings("unchecked")
    private static MantleChunk<Matter> chunk(Matter matter) {
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        when(chunk.exists(0)).thenReturn(true);
        when(chunk.get(0)).thenReturn(matter);
        doAnswer(invocation -> {
            assertTrue(Thread.holdsLock(chunk));
            Class<Object> type = invocation.getArgument(0);
            Consumer4<Integer, Integer, Integer, Object> consumer = invocation.getArgument(1);
            if (!matter.hasSlice(type)) {
                return null;
            }
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        Object value = matter.getSlice(type).get(x, y, z);
                        if (value != null) {
                            consumer.accept(x, y, z, value);
                        }
                    }
                }
            }
            return null;
        }).when(chunk).iterate(any(), any());
        return chunk;
    }
}
