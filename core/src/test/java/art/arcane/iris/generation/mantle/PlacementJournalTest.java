package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PlacementJournalTest {
    private static final int CHUNK_X = -1;
    private static final int CHUNK_Z = -2;
    private static final int NEVER = -1;

    private final NativeBlockState base = new KeyedBlockState("minecraft:stone");
    private final NativeBlockState plain = new KeyedBlockState("minecraft:dirt");
    private final NativeBlockState custom = custom(base, "iris:custom");
    private final Object[] originals = {new KeyedBlockState("minecraft:sand"), "original@1", new TreeBlockMaterial("minecraft:birch_log"),
            new TileWrapper(new TileData("minecraft:chest", new KMap<>())), Identifier.fromString("iris:original"),
            new MatterCavern(true, "original", (byte) 0), new Marker("original"), 7, 7L};
    private final Object[] values = {plain, base, custom, custom(plain, "iris:other"), "object@1", "object@2",
            new TreeBlockMaterial("minecraft:oak_log"), new TileWrapper(new TileData("minecraft:barrel", new KMap<>())), Identifier.fromString("iris:written"),
            new MatterCavern(true, "", (byte) 0), new Marker("first"), new Marker("second"), 42, 42L};

    @Test
    public void aCustomBlockOverAPlainOneIsUndoneHoweverMuchLiesBetween() {
        for (int filled : new int[]{0, 1, 2, 30, 31, 32, 33, 126, 127, 128, 129, 300}) {
            Land land = new Land();
            List<Write> writes = new ArrayList<>();
            writes.add(write(0, plain));
            for (int index = 1; index <= filled; index++) {
                for (Object original : originals) {
                    land.held.put(new Cell(x(index), y(index), z(index), typeOf(original)), original);
                }
                writes.add(write(index, plain));
            }
            writes.add(write(0, custom));
            writes.add(write(0, "object@1"));
            check(land, writes, writes.size() - 2);
            check(land, writes, writes.size() - 1);
        }
    }

    @Test
    public void typesWithoutAKindOfTheirOwnKeepAnOriginalEach() {
        Land land = new Land();
        land.held.put(new Cell(x(0), y(0), z(0), Integer.class), 7);
        List<Write> writes = List.of(write(0, new Marker("first")), write(0, 42), write(0, new Marker("second")), write(0, 42L), write(0, 43));
        check(land, writes, 4);
        assertEquals(List.of(new Original(new Cell(x(0), y(0), z(0), Long.class), null),
                new Original(new Cell(x(0), y(0), z(0), Integer.class), 7),
                new Original(new Cell(x(0), y(0), z(0), Marker.class), null)), undone(land.held, writes, 4));
    }

    @Test
    public void mixedWritesAreUndoneInReverse() {
        for (int seed = 0; seed < 80; seed++) {
            Random random = new Random(seed);
            Land land = new Land();
            for (int index = 0; index < 12; index++) {
                for (Object original : originals) {
                    if (random.nextBoolean()) {
                        land.held.put(new Cell(x(index), y(index), z(index), typeOf(original)), original);
                    }
                }
            }
            List<Write> writes = new ArrayList<>();
            writes.add(write(0, values[random.nextInt(values.length)]));
            for (int count = random.nextInt(60); count > 0; count--) {
                Write write = write(random.nextInt(12), values[random.nextInt(values.length)]);
                writes.add(random.nextInt(8) == 0 ? new Write(write.x() + 16, write.y(), write.z(), write.value()) : write);
            }
            check(land, writes, random.nextInt(published(writes).size()));
        }
    }

    @Test
    public void aRestoreThatFailsLeavesTheOthersToRun() {
        Land land = new Land();
        List<Write> writes = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            for (Object original : originals) {
                land.held.put(new Cell(x(index), y(index), z(index), typeOf(original)), original);
            }
            writes.add(write(index, index == 2 ? custom : plain));
        }
        Map<Cell, Object> before = Map.copyOf(land.held);
        RuntimeException tile = new IllegalStateException("tile");
        RuntimeException block = new IllegalArgumentException("block");
        land.broken.put(new Cell(x(1), y(1), z(1), TileWrapper.class), tile);
        land.broken.put(new Cell(x(2), y(2), z(2), NativeBlockState.class), block);
        land.broken.put(new Cell(x(3), y(3), z(3), Identifier.class), land.failure);
        ObjectDestinationTransaction transaction = transaction(land, writes);
        land.failAt(3);

        assertSame(land.failure, assertThrows(IllegalStateException.class, transaction::commit));

        assertArrayEquals(new Throwable[]{block, tile}, land.failure.getSuppressed());
        List<Original> undone = undone(before, writes, 3);
        assertEquals(undone, land.restored);
        for (Original original : undone) {
            if (!land.broken.containsKey(original.cell())) {
                assertEquals(original.value(), land.held.get(original.cell()));
            }
        }
    }

    /** Fails the same transaction twice, then lets it through, and leaves the land as it was. */
    private static void check(Land land, List<Write> writes, int failing) {
        Map<Cell, Object> before = Map.copyOf(land.held);
        ObjectDestinationTransaction transaction = transaction(land, writes);
        for (int attempt = 0; attempt < 2; attempt++) {
            land.failAt(failing);
            assertSame(land.failure, assertThrows(IllegalStateException.class, transaction::commit));
            assertEquals(undone(before, writes, failing), land.restored);
            assertEquals(before, land.held);
            assertEquals(0, land.failure.getSuppressed().length);
        }
        land.failAt(NEVER);
        transaction.commit();
        Map<Cell, Object> after = new HashMap<>(before);
        published(writes).forEach(write -> write.apply(after));
        assertEquals(after, land.held);
        assertEquals(List.of(), land.restored);
        land.held.clear();
        land.held.putAll(before);
    }

    /** What has to be restored, and in which order, when this published write fails. */
    private static List<Original> undone(Map<Cell, Object> before, List<Write> writes, int failing) {
        Map<Cell, Object> world = new HashMap<>(before);
        Set<Cell> captured = new HashSet<>();
        List<Original> kept = new ArrayList<>();
        for (Write write : published(writes).subList(0, failing + 1)) {
            capture(world, captured, kept, write.cell(typeOf(write.value())), true);
            if (write.value() instanceof NativeBlockState state) {
                capture(world, captured, kept, write.cell(TileWrapper.class), false);
                capture(world, captured, kept, write.cell(TreeBlockMaterial.class), false);
                capture(world, captured, kept, write.cell(Identifier.class), state.isCustom());
            }
            write.apply(world);
        }
        return kept.reversed();
    }

    private static void capture(Map<Cell, Object> world, Set<Cell> captured, List<Original> kept, Cell cell, boolean missingToo) {
        Object value = world.get(cell);
        if ((value != null || missingToo) && captured.add(cell)) {
            kept.add(new Original(cell, value));
        }
    }

    private static List<Write> published(List<Write> writes) {
        return writes.stream().filter(write -> write.x() >> 4 == CHUNK_X && write.z() >> 4 == CHUNK_Z).toList();
    }

    private static ObjectDestinationTransaction transaction(Land land, List<Write> writes) {
        ObjectDestinationTransaction transaction = new ObjectDestinationTransaction(land.writer(), CHUNK_X, CHUNK_Z);
        for (Write write : writes) {
            if (write.value() instanceof NativeBlockState state) {
                transaction.set(write.x(), write.y(), write.z(), state);
            } else {
                transaction.setData(write.x(), write.y(), write.z(), write.value());
            }
        }
        assertEquals(writes.size(), transaction.mutationCheckpoint());
        return transaction;
    }

    private static Write write(int index, Object value) {
        return new Write(x(index), y(index), z(index), value);
    }

    private static int x(int index) {
        return (CHUNK_X << 4) + (index & 15);
    }

    private static int y(int index) {
        return 1 + (index >> 8);
    }

    private static int z(int index) {
        return (CHUNK_Z << 4) + ((index >> 4) & 15);
    }

    private static Class<?> typeOf(Object value) {
        return value instanceof NativeBlockState ? NativeBlockState.class : value.getClass();
    }

    private static NativeBlockState custom(NativeBlockState base, String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.isCustom()).thenReturn(true);
        when(state.deferredPlacementKey()).thenReturn(key);
        when(state.placementBaseState()).thenReturn(base);
        return state;
    }

    private record Cell(int x, int y, int z, Class<?> type) {
    }

    private record Original(Cell cell, Object value) {
    }

    private record Marker(String value) {
    }

    private record Write(int x, int y, int z, Object value) {
        private Cell cell(Class<?> type) {
            return new Cell(x, y, z, type);
        }

        private void apply(Map<Cell, Object> world) {
            if (!(value instanceof NativeBlockState state)) {
                world.put(cell(typeOf(value)), value);
                return;
            }
            world.remove(cell(TileWrapper.class));
            world.remove(cell(TreeBlockMaterial.class));
            world.remove(cell(Identifier.class));
            world.put(cell(NativeBlockState.class), state.isCustom() ? state.placementBaseState() : state);
            if (state.isCustom()) {
                world.put(cell(Identifier.class), Identifier.fromString(state.deferredPlacementKey()));
            }
        }
    }

    /** A world of single values. The write that fails has already changed it by then. */
    private static final class Land {
        private final Map<Cell, Object> held = new HashMap<>();
        private final Map<Cell, RuntimeException> broken = new HashMap<>();
        private final List<Original> restored = new ArrayList<>();
        private final IllegalStateException failure = new IllegalStateException("publication failed");
        private int writesLeft = NEVER;

        private void failAt(int write) {
            writesLeft = write;
            restored.clear();
        }

        private void publish(Write write) {
            write.apply(held);
            if (writesLeft-- == 0) {
                throw failure;
            }
        }

        private void restore(Cell cell, Object value) {
            restored.add(new Original(cell, value));
            RuntimeException fault = broken.get(cell);
            if (fault != null) {
                throw fault;
            }
            if (value == null) {
                held.remove(cell);
            } else {
                held.put(cell, value);
            }
        }

        @SuppressWarnings("unchecked")
        private MantleWriter writer() {
            MantleWriter writer = mock(MantleWriter.class);
            Mantle<Matter> mantle = mock(Mantle.class);
            when(mantle.getWorldHeight()).thenReturn(256);
            when(writer.getMantle()).thenReturn(mantle);
            when(writer.getDataIfPresent(anyInt(), anyInt(), anyInt(), any())).thenAnswer(call ->
                    held.get(new Cell(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3))));
            doAnswer(call -> {
                publish(new Write(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3)));
                return null;
            }).when(writer).setData(anyInt(), anyInt(), anyInt(), any());
            doAnswer(call -> {
                publish(new Write(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3)));
                return null;
            }).when(writer).set(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
            doAnswer(call -> {
                restore(new Cell(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3)), call.getArgument(4));
                return null;
            }).when(writer).restoreData(anyInt(), anyInt(), anyInt(), any(), any());
            doAnswer(call -> {
                call.<Runnable>getArgument(2).run();
                return null;
            }).when(writer).withChunkFence(anyInt(), anyInt(), any(Runnable.class));
            return writer;
        }
    }
}
