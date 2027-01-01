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
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Puts an engine's loaded tectonic plates under the memory budget. Plates are saved and unloaded, oldest idle first,
 * when the budget cuts them. A plate in use is read back at once, so the budget cuts those only when nothing else is left.
 */
public final class TectonicPlateParticipant implements MemoryBudget.Participant {
    private static final int PLATE_CHUNKS = 32;
    /** Pause after weighing the plates in use, in multiples of the time it took: one percent of one thread. */
    private static final long WEIGHING_INTERVAL = 99L;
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
    private final LongSupplier clock;
    private final LongSupplier ticker;
    private Long2ObjectOpenHashMap<PlateWeight> weights = new Long2ObjectOpenHashMap<>();
    private long weighingDue;
    private long lastWindowStart;
    private long windowStart;

    public TectonicPlateParticipant(String name, Mantle<Matter> mantle) {
        this(name, mantle, System::currentTimeMillis, System::nanoTime);
    }

    TectonicPlateParticipant(String name, Mantle<Matter> mantle, LongSupplier clock, LongSupplier ticker) {
        this.name = Objects.requireNonNull(name, "Participant name");
        this.mantle = Objects.requireNonNull(mantle, "Mantle");
        this.clock = Objects.requireNonNull(clock, "Clock");
        this.ticker = Objects.requireNonNull(ticker, "Ticker");
        this.weighingDue = ticker.getAsLong();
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
    public synchronized long weightBytes() {
        weigh();
        return total();
    }

    @Override
    public synchronized long idleBytes() {
        long idle = 0L;
        for (PlateWeight weight : weights.values()) {
            if (weight.idle()) {
                idle += weight.bytes();
            }
        }
        return idle;
    }

    @Override
    public double savedNanos(long hits) {
        return Double.POSITIVE_INFINITY;
    }

    @Override
    public boolean writesWhatItDrops() {
        return true;
    }

    @Override
    public synchronized void startWindow() {
        lastWindowStart = windowStart;
        windowStart = clock.getAsLong();
    }

    @Override
    public synchronized void limit(long bytes) {
        while (!mantle.isClosed()) {
            Map<Long, TectonicPlate<Matter>> loaded = mantle.getLoadedRegions();
            weights.keySet().removeIf((long key) -> !loaded.containsKey(key));
            if (total() <= bytes) {
                return;
            }
            try {
                if (!mantle.saveOldestIdleTectonicPlate()) {
                    return;
                }
            } catch (MantleClosedException closed) {
                return;
            }
        }
    }

    private long total() {
        long total = 0L;
        for (PlateWeight weight : weights.values()) {
            total += weight.bytes();
        }
        return total;
    }

    /**
     * An idle plate no longer changes and is weighed one last time. The others are weighed again once that is due.
     */
    private void weigh() {
        Long2ObjectOpenHashMap<PlateWeight> plates = new Long2ObjectOpenHashMap<>();
        if (!mantle.isClosed()) {
            long started = ticker.getAsLong();
            boolean due = started - weighingDue >= 0L;
            for (Map.Entry<Long, TectonicPlate<Matter>> entry : mantle.getLoadedRegions().entrySet()) {
                long region = entry.getKey();
                TectonicPlate<Matter> plate = entry.getValue();
                boolean idle = mantle.lastUsed(region) < lastWindowStart;
                PlateWeight known = weights.get(region);
                boolean keep = known != null && known.plate().refersTo(plate) && (idle ? known.idle() : !due);
                plates.put(region, keep ? known : new PlateWeight(new WeakReference<>(plate), plateBytes(plate), idle));
            }
            if (due) {
                long finished = ticker.getAsLong();
                weighingDue = finished + (finished - started) * WEIGHING_INTERVAL;
            }
        }
        weights = plates;
    }

    private record PlateWeight(WeakReference<TectonicPlate<Matter>> plate, long bytes, boolean idle) {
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
     * at one byte per voxel, the width that holds up to 256 distinct states. Mapped slices are weighed at one hash node
     * and boxed index per present voxel. PreObjectMatter shares its indexes but owns cells, which are not counted.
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
