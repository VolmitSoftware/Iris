package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.volmlib.util.hunk.storage.PaletteOrHunk;
import art.arcane.volmlib.util.mantle.MantleClosedException;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterSlice;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.Map;
import java.util.Objects;

/**
 * Puts an engine's loaded tectonic plates under the memory budget. Plates are saved and unloaded, oldest idle first,
 * when the budget cuts them. Plates report no hits, so the budget cuts them before caches that save rebuild work.
 */
public final class TectonicPlateParticipant implements MemoryBudget.Participant {
    private static final int PLATE_CHUNKS = 32;
    private static final long PLATE_BYTES = HeapBytes.object(4L * HeapBytes.REFERENCE + 3L * Integer.BYTES)
            + HeapBytes.array((long) PLATE_CHUNKS * PLATE_CHUNKS, HeapBytes.REFERENCE);
    private static final long CHUNK_BYTES = HeapBytes.object(4L * HeapBytes.REFERENCE + 6L * Integer.BYTES + 2L);
    private static final long MATTER_BYTES = HeapBytes.object(2L * HeapBytes.REFERENCE + 3L * Integer.BYTES)
            + HeapBytes.object(6L * HeapBytes.REFERENCE + Long.BYTES + 3L * Integer.BYTES);
    private static final long SLICE_BYTES = HeapBytes.object(4L * HeapBytes.REFERENCE + 3L * Integer.BYTES)
            + HeapBytes.object(3L * HeapBytes.REFERENCE + Integer.BYTES);
    private static final long MAPPED_VOXEL_BYTES = HeapBytes.object(3L * HeapBytes.REFERENCE + Integer.BYTES)
            + HeapBytes.object(Integer.BYTES) + 2L * HeapBytes.REFERENCE;

    private final String name;
    private final Mantle<Matter> mantle;
    private final CacheMeter meter = new CacheMeter();

    public TectonicPlateParticipant(String name, Mantle<Matter> mantle) {
        this.name = Objects.requireNonNull(name, "Participant name");
        this.mantle = Objects.requireNonNull(mantle, "Mantle");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public long weightBytes() {
        long total = 0L;
        for (long bytes : weigh().values()) {
            total += bytes;
        }
        return total;
    }

    @Override
    public void limit(long bytes) {
        Long2LongOpenHashMap plates = weigh();
        long weight = 0L;
        for (long plate : plates.values()) {
            weight += plate;
        }
        while (weight > bytes && !mantle.isClosed()) {
            try {
                if (!mantle.saveOldestIdleTectonicPlate()) {
                    return;
                }
            } catch (MantleClosedException closed) {
                return;
            }
            Map<Long, TectonicPlate<Matter>> loaded = mantle.getLoadedRegions();
            ObjectIterator<Long2LongMap.Entry> entries = plates.long2LongEntrySet().fastIterator();
            while (entries.hasNext()) {
                Long2LongMap.Entry entry = entries.next();
                if (!loaded.containsKey(entry.getLongKey())) {
                    weight -= entry.getLongValue();
                    entries.remove();
                }
            }
        }
    }

    private Long2LongOpenHashMap weigh() {
        Long2LongOpenHashMap plates = new Long2LongOpenHashMap();
        if (mantle.isClosed()) {
            return plates;
        }
        for (Map.Entry<Long, TectonicPlate<Matter>> entry : mantle.getLoadedRegions().entrySet()) {
            plates.put(entry.getKey().longValue(), plateBytes(entry.getValue()));
        }
        return plates;
    }

    static long plateBytes(TectonicPlate<Matter> plate) {
        long bytes = PLATE_BYTES;
        for (int x = 0; x < PLATE_CHUNKS; x++) {
            for (int z = 0; z < PLATE_CHUNKS; z++) {
                MantleChunk<Matter> chunk = plate.get(x, z);
                if (chunk != null) {
                    bytes += chunkBytes(chunk);
                }
            }
        }
        return bytes;
    }

    private static long chunkBytes(MantleChunk<Matter> chunk) {
        int sections = chunk.sectionCount();
        long bytes = CHUNK_BYTES + HeapBytes.array(sections, HeapBytes.REFERENCE);
        for (int section = 0; section < sections; section++) {
            Matter matter = chunk.get(section);
            if (matter == null) {
                continue;
            }
            long volume = (long) matter.getWidth() * matter.getHeight() * matter.getDepth();
            bytes += MATTER_BYTES;
            for (MatterSlice<?> slice : matter.getSliceMap().values()) {
                bytes += sliceBytes(slice, volume);
            }
        }
        return bytes;
    }

    /**
     * Palette slices pack ids into longs; VolmLib does not expose the id width, so a non-empty palette slice is weighed
     * at one byte per voxel, the width that holds up to 256 distinct states. Mapped slices hold one hash node and boxed
     * index per present voxel.
     */
    private static long sliceBytes(MatterSlice<?> slice, long volume) {
        if (slice instanceof PaletteOrHunk<?> storage && storage.isPalette()) {
            return slice.getEntryCount() == 0 ? SLICE_BYTES : SLICE_BYTES + HeapBytes.array(volume, Byte.BYTES);
        }
        if (slice.isMapped()) {
            return SLICE_BYTES + (long) slice.getEntryCount() * MAPPED_VOXEL_BYTES;
        }
        return SLICE_BYTES + HeapBytes.array(volume, HeapBytes.REFERENCE);
    }
}
