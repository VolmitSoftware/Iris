package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * The originals an object pass overwrote, journaled per block in a {@link PreObjectMatterCell} slice so a prerequisite
 * read sees the mantle as it stood before objects, and a rollback can put a block back.
 */
final class PreObjectJournal {
    private PreObjectJournal() {
    }

    /** Journals the value the next write of {@code type} replaces, unless this block already holds an original. */
    static void captureOriginal(Matter matter, int x, int y, int z, Class<?> type) {
        if (!isPreObjectType(type)) {
            return;
        }

        int localX = x & 15;
        int localY = y & 15;
        int localZ = z & 15;
        MatterSlice<PreObjectMatterCell> journal = matter.slice(PreObjectMatterCell.class);
        PreObjectMatterCell current = journal.get(localX, localY, localZ);
        if (current != null && current.captures(type)) {
            return;
        }
        Object original = rawValue(matter, localX, localY, localZ, type);
        PreObjectMatterCell updated;
        if (type == NativeBlockState.class) {
            updated = current == null
                    ? PreObjectMatterCell.block((NativeBlockState) original)
                    : current.captureBlock((NativeBlockState) original);
        } else if (type == String.class) {
            updated = current == null
                    ? PreObjectMatterCell.string((String) original)
                    : current.captureString((String) original);
        } else {
            updated = current == null
                    ? PreObjectMatterCell.cavern((MatterCavern) original)
                    : current.captureCavern((MatterCavern) original);
        }
        journal.set(localX, localY, localZ, updated);
    }

    /** The value of {@code type} at a block as it stood before objects: the journaled original, else the current one. */
    static <T> T prerequisiteValue(Matter matter, int x, int y, int z, Class<T> type) {
        if (isPreObjectType(type) || type == HydrologyCaveCell.class) {
            PreObjectMatterCell cell = preObjectCell(matter, x, y, z);
            if (cell != null && cell.captures(type)) {
                return cell.original(type);
            }
        }
        MatterSlice<T> slice = matter.getSlice(type);
        return slice == null ? null : slice.get(x & 15, y & 15, z & 15);
    }

    @SuppressWarnings("unchecked")
    static void restoreRaw(Matter matter, int x, int y, int z, Class<?> type, Object value) {
        MatterSlice<Object> slice;
        if (value == null) {
            slice = (MatterSlice<Object>) matter.getSlice(type);
            if (slice == null) {
                return;
            }
        } else {
            slice = matter.slice(type);
        }
        slice.set(x & 15, y & 15, z & 15, value);
    }

    private static boolean isPreObjectType(Class<?> type) {
        return type == NativeBlockState.class || type == String.class || type == MatterCavern.class;
    }

    private static PreObjectMatterCell preObjectCell(Matter matter, int x, int y, int z) {
        if (matter == null) {
            return null;
        }
        MatterSlice<PreObjectMatterCell> slice = matter.getSlice(PreObjectMatterCell.class);
        return slice == null ? null : slice.get(x & 15, y & 15, z & 15);
    }

    private static Object rawValue(Matter matter, int x, int y, int z, Class<?> type) {
        MatterSlice<?> slice = matter.getSlice(type);
        return slice == null ? null : slice.get(x, y, z);
    }
}
