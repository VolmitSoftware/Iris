package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** The cave cells, blocks and update marks one or more placers left in the mantle, which like the real one takes no block over a cave cell. */
final class RecordedCells {
    final Map<Long, HydrologyCaveCell> cells = new HashMap<>();
    final Map<Long, Object> updates = new HashMap<>();
    final Map<Long, NativeBlockState> blocks = new HashMap<>();
    final MantleWriter writer = mock(MantleWriter.class, withSettings().stubOnly());
    private boolean fenced;

    RecordedCells() {
        doAnswer(invocation -> {
            long key = CavePos.pack(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
            Object value = invocation.getArgument(3);
            if (!fenced) {
                throw new AssertionError("a cave cell was written outside its chunk fence");
            }
            if (value instanceof HydrologyCaveCell cell) {
                cells.put(key, cell);
            } else if (value instanceof NativeBlockState block) {
                if (!cells.containsKey(key)) {
                    blocks.put(key, block);
                }
            } else {
                updates.put(key, value);
            }
            return null;
        }).when(writer).setData(anyInt(), anyInt(), anyInt(), any());
        when(writer.getDataIfPresent(anyInt(), anyInt(), anyInt(), eq(HydrologyCaveCell.class))).thenAnswer(invocation ->
                cells.get(CavePos.pack(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2))));
        doAnswer(invocation -> {
            fenced = true;
            invocation.<Runnable>getArgument(2).run();
            fenced = false;
            return null;
        }).when(writer).withChunkFence(anyInt(), anyInt(), any(Runnable.class));
    }

    HydrologyCaveCell at(int x, int y, int z) {
        return cells.get(CavePos.pack(x, y, z));
    }

    HydrologyCaveAction action(int x, int y, int z) {
        HydrologyCaveCell cell = at(x, y, z);
        return cell == null ? null : cell.action();
    }

    boolean updating(int x, int y, int z) {
        return UpdateMatter.ON.equals(updates.get(CavePos.pack(x, y, z)));
    }

    Set<Long> of(HydrologyCaveAction action) {
        return of(Set.of(action));
    }

    Set<Long> of(Collection<HydrologyCaveAction> actions) {
        Set<Long> found = new TreeSet<>();
        for (Map.Entry<Long, HydrologyCaveCell> entry : cells.entrySet()) {
            if (actions.contains(entry.getValue().action())) {
                found.add(entry.getKey());
            }
        }
        return found;
    }
}
