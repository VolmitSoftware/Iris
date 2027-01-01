package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PlacementOverlayTest {
    private static final Object UNSET = new Object();
    private static final List<Class<?>> TYPES = List.of(NativeBlockState.class, HydrologyCaveCell.class, MatterCavern.class,
            String.class, Identifier.class, TileWrapper.class, TreeBlockMaterial.class, Marker.class, Integer.class, Long.class);
    private static final int[][] DISTANT = {{0, 5, 0}, {0, 5 + 256, 0}, {0, 5 + 4096, 0}, {-1, 5, -1}, {0, 5, 1 << 26}, {1 << 26, 5, 0},
            {Integer.MIN_VALUE, 5, Integer.MAX_VALUE}, {Integer.MAX_VALUE, 5, Integer.MIN_VALUE},
            {Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE}, {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}};

    private final NativeBlockState base = new KeyedBlockState("minecraft:stone");
    private final NativeBlockState custom = custom(base, "iris:custom");
    private final Object[] values = {new KeyedBlockState("minecraft:dirt"), custom, "object@1", "object@2",
            new TreeBlockMaterial("minecraft:oak_log"), new TileWrapper(null), Identifier.fromString("iris:written"),
            new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, "water"), new MatterCavern(true, "", (byte) 0),
            new Marker("first"), new Marker("second"), 42, 42L};

    @Test
    public void everyKindFindsItsOwnType() {
        for (MutationKind kind : MutationKind.values()) {
            assertSame(kind, MutationKind.at(kind.ordinal()));
            if (kind != MutationKind.OTHER) {
                assertSame(kind, MutationKind.ofType(kind.type));
            }
        }
        for (MutationKind kind : List.of(MutationKind.IDENTIFIER, MutationKind.TILE, MutationKind.TREE_MATERIAL)) {
            assertEquals(MutationKind.BLOCK.bit | kind.bit, kind.decidedBy);
        }
        assertSame(MutationKind.OTHER, MutationKind.ofType(Marker.class));
        assertSame(MutationKind.OTHER, MutationKind.ofType(Integer.class));
    }

    @Test
    public void readsMatchReplayedWritesThroughRollbacksOfAWrappingRun() {
        List<int[]> positions = positionsAtTheEndOfTheTable(64);
        for (int seed = 0; seed < 8; seed++) {
            check(positions, new Random(seed));
        }
    }

    @Test
    public void distantPositionsStayApartThroughRollbacks() {
        List<int[]> positions = new ArrayList<>(List.of(DISTANT));
        for (int index = 0; index < 300; index++) {
            positions.add(new int[]{index * 31 - 4000, index % 96, 4000 - index * 17});
        }
        for (int seed = 0; seed < 4; seed++) {
            check(positions, new Random(seed));
        }
    }

    @Test
    public void rollbackTellsUnsetFromCleared() {
        MutationLog log = new MutationLog();
        PlacementOverlay overlay = new PlacementOverlay(log);
        TileWrapper tile = new TileWrapper(null);
        add(overlay, new Write(1, 2, 3, "object@1"));
        int checkpoint = log.size();
        add(overlay, new Write(1, 2, 3, base));

        int cleared = overlay.deciding(overlay.last(1, 2, 3), TileWrapper.class);
        assertEquals(checkpoint, cleared);
        assertNull(overlay.value(cleared, TileWrapper.class));

        add(overlay, new Write(1, 2, 3, tile));
        assertSame(tile, overlay.find(overlay.last(1, 2, 3), TileWrapper.class));
        add(overlay, new Write(1, 2, 3, custom));
        assertNull(overlay.find(overlay.last(1, 2, 3), TileWrapper.class));
        assertEquals(Identifier.fromString("iris:custom"), overlay.find(overlay.last(1, 2, 3), Identifier.class));

        overlay.rollBack(checkpoint);

        for (Class<?> type : List.of(NativeBlockState.class, TileWrapper.class, TreeBlockMaterial.class, Identifier.class)) {
            assertEquals(PlacementOverlay.NONE, overlay.deciding(overlay.last(1, 2, 3), type));
        }
        assertEquals("object@1", overlay.find(overlay.last(1, 2, 3), String.class));

        overlay.rollBack(0);
        assertEquals(PlacementOverlay.NONE, overlay.last(1, 2, 3));
    }

    @Test
    public void anEmptyOverlayHoldsNoColumn() {
        PlacementOverlay overlay = new PlacementOverlay(new MutationLog());
        for (int[] position : DISTANT) {
            assertFalse(overlay.mayHold(position[0], position[2]));
        }
    }

    private void check(List<int[]> positions, Random random) {
        MutationLog log = new MutationLog();
        PlacementOverlay overlay = new PlacementOverlay(log);
        List<Write> writes = new ArrayList<>();
        // Every position once first, so that the table is as full as it gets before anything is taken back.
        for (int[] position : positions) {
            writes.add(new Write(position[0], position[1], position[2], values[random.nextInt(values.length)]));
        }
        writes.forEach(write -> add(overlay, write));
        verify(positions, writes, overlay);
        for (int round = 0; round < 12; round++) {
            int checkpoint = random.nextInt(writes.size() + 1);
            overlay.rollBack(checkpoint);
            writes.subList(checkpoint, writes.size()).clear();
            assertEquals(checkpoint, log.size());
            verify(positions, writes, overlay);
            for (int count = random.nextInt(positions.size() * 2) + 1; count > 0; count--) {
                int[] position = positions.get(random.nextInt(positions.size()));
                Write write = new Write(position[0], position[1], position[2], values[random.nextInt(values.length)]);
                writes.add(write);
                add(overlay, write);
            }
            verify(positions, writes, overlay);
        }
    }

    private static void verify(List<int[]> positions, List<Write> writes, PlacementOverlay overlay) {
        for (int[] position : positions) {
            List<Write> here = writes.stream()
                    .filter(write -> write.x() == position[0] && write.y() == position[1] && write.z() == position[2]).toList();
            int last = overlay.last(position[0], position[1], position[2]);
            assertEquals(here.isEmpty(), last == PlacementOverlay.NONE);
            assertTrue(here.isEmpty() || overlay.mayHold(position[0], position[2]));
            for (Class<?> type : TYPES) {
                Object expected = replay(here, type);
                int deciding = overlay.deciding(last, type);
                assertEquals(expected == UNSET, deciding == PlacementOverlay.NONE);
                if (expected != UNSET) {
                    assertEquals(expected, overlay.value(deciding, type));
                }
            }
        }
    }

    /** Null when the last word on the type was a block that clears it. */
    private static Object replay(List<Write> writes, Class<?> type) {
        Object held = UNSET;
        for (Write write : writes) {
            if (!(write.value() instanceof NativeBlockState state)) {
                held = write.value().getClass() == type ? write.value() : held;
            } else if (type == NativeBlockState.class) {
                held = state.isCustom() ? state.placementBaseState() : state;
            } else if (type == Identifier.class) {
                held = state.isCustom() ? Identifier.fromString(state.deferredPlacementKey()) : null;
            } else if (type == TileWrapper.class || type == TreeBlockMaterial.class) {
                held = null;
            }
        }
        return held;
    }

    private static List<int[]> positionsAtTheEndOfTheTable(int count) {
        List<int[]> positions = new ArrayList<>(count);
        for (int x = 0; positions.size() < count; x++) {
            // The last four slots of 128 are also the last four of 64, so the run wraps before and after the table grows.
            if ((PlacementOverlay.home(x, 7, -x) & 127) >= 124) {
                positions.add(new int[]{x, 7, -x});
            }
        }
        return positions;
    }

    private static void add(PlacementOverlay overlay, Write write) {
        boolean custom = write.value() instanceof NativeBlockState state && state.isCustom();
        overlay.add(write.x(), write.y(), write.z(), write.value(), custom, false, ObjectWaterRule.KEEP_OUT);
    }

    private static NativeBlockState custom(NativeBlockState base, String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.isCustom()).thenReturn(true);
        when(state.deferredPlacementKey()).thenReturn(key);
        when(state.placementBaseState()).thenReturn(base);
        return state;
    }

    private record Write(int x, int y, int z, Object value) {
    }

    private record Marker(String value) {
    }
}
