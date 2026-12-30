package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.hunk.bits.DataContainer;
import art.arcane.volmlib.util.hunk.storage.MappedHunk;
import art.arcane.volmlib.util.hunk.storage.PaletteOrHunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;

/**
 * The terrain view of one mantle chunk's cavern and hydrology cells (journaled pre-object values win),
 * copied once under the chunk monitor. Terrain components finish before any content write reaches a
 * chunk and every mantle-writer write journals the value it replaces, so the view holds while the chunk
 * generates; the raw writers that run after sCave (dimension stack clearing, continuation restore) drop
 * it from the chunk context instead.
 */
public final class CaveTerrainSnapshot {
    private static final int SECTION_VOLUME = 4096;

    private final int chunkX;
    private final int chunkZ;
    private final Cells<MatterCavern>[] caverns;
    private final Cells<HydrologyCaveCell>[] hydrology;
    private boolean hydrologyPresent;
    private volatile long retainedBytes;

    @SuppressWarnings("unchecked")
    private CaveTerrainSnapshot(int chunkX, int chunkZ, int sections) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        caverns = new Cells[sections];
        hydrology = new Cells[sections];
    }

    public static CaveTerrainSnapshot capture(MantleChunk<Matter> chunk, int chunkX, int chunkZ) {
        Objects.requireNonNull(chunk, "Terrain mantle chunk");
        synchronized (chunk) {
            int sections = chunk.sectionCount();
            CaveTerrainSnapshot snapshot = new CaveTerrainSnapshot(chunkX, chunkZ, sections);
            for (int section = 0; section < sections; section++) {
                if (!chunk.exists(section)) {
                    continue;
                }
                Matter matter = chunk.get(section);
                if (matter != null) {
                    snapshot.captureSection(section, matter);
                }
            }
            return snapshot;
        }
    }

    public boolean covers(int chunkX, int chunkZ) {
        return this.chunkX == chunkX && this.chunkZ == chunkZ;
    }

    public boolean hasHydrology() {
        return hydrologyPresent;
    }

    public long estimatedRetainedBytes() {
        long cached = retainedBytes;
        if (cached != 0L) {
            return cached;
        }
        long bytes = 80L + ((long) caverns.length + hydrology.length) * 8L;
        for (Cells<MatterCavern> section : caverns) {
            if (section != null) {
                bytes += section.retainedBytes((MatterCavern cell) -> 96L + (long) cell.getCustomBiome().length() * 2L);
            }
        }
        for (Cells<HydrologyCaveCell> section : hydrology) {
            if (section != null) {
                bytes += section.retainedBytes((HydrologyCaveCell cell) -> 208L + (long) cell.fluidProfileKey().length() * 2L);
            }
        }
        retainedBytes = bytes;
        return bytes;
    }

    public MatterCavern cavern(int x, int y, int z) {
        if (y < 0) {
            return null;
        }
        int section = y >> 4;
        if (section >= caverns.length) {
            return null;
        }
        Cells<MatterCavern> cells = caverns[section];
        return cells == null ? null : cells.get(index(x, y, z));
    }

    public HydrologyCaveCell hydrology(int x, int y, int z) {
        if (!hydrologyPresent || y < 0) {
            return null;
        }
        int section = y >> 4;
        if (section >= hydrology.length) {
            return null;
        }
        Cells<HydrologyCaveCell> cells = hydrology[section];
        return cells == null ? null : cells.get(index(x, y, z));
    }

    public MatterCavern composedCavern(int x, int y, int z) {
        HydrologyCaveCell cell = hydrology(x, y, z);
        return cell != null ? cell.asCavern() : cavern(x, y, z);
    }

    /**
     * Visits every cell holding a cavern or a hydrology cell, section by section in slice position order.
     */
    public void forEachCell(CellConsumer consumer) {
        for (int section = 0; section < caverns.length; section++) {
            Cells<MatterCavern> sectionCaverns = caverns[section];
            Cells<HydrologyCaveCell> sectionHydrology = hydrologyPresent ? hydrology[section] : null;
            if (sectionCaverns == null && sectionHydrology == null) {
                continue;
            }
            int baseY = section << 4;
            if (sectionHydrology == null && sectionCaverns.ids != null) {
                // Zero is the absence marker. Avoid two palette lookups on empty rock.
                byte[] ids = sectionCaverns.ids;
                Object[] values = sectionCaverns.values;
                for (int position = 0; position < SECTION_VOLUME; position++) {
                    int id = ids[position] & 255;
                    if (id != 0) {
                        consumer.accept(position & 15, baseY + ((position >> 4) & 15), position >> 8,
                                (MatterCavern) values[id], null);
                    }
                }
                continue;
            }
            for (int position = 0; position < SECTION_VOLUME; position++) {
                MatterCavern cavern = sectionCaverns == null ? null : sectionCaverns.get(position);
                HydrologyCaveCell cell = sectionHydrology == null ? null : sectionHydrology.get(position);
                if (cavern != null || cell != null) {
                    consumer.accept(position & 15, baseY + ((position >> 4) & 15), position >> 8, cavern, cell);
                }
            }
        }
    }

    private void captureSection(int section, Matter matter) {
        caverns[section] = Cells.copy(matter.getSlice(MatterCavern.class));
        hydrology[section] = Cells.copy(matter.getSlice(HydrologyCaveCell.class));
        MatterSlice<PreObjectMatterCell> journal = matter.getSlice(PreObjectMatterCell.class);
        if (journal instanceof MappedHunk<?> mapped) {
            @SuppressWarnings("unchecked")
            Map<Integer, PreObjectMatterCell> entries = (Map<Integer, PreObjectMatterCell>) mapped.getData();
            for (Map.Entry<Integer, PreObjectMatterCell> entry : entries.entrySet()) {
                restoreOriginals(section, entry.getKey(), entry.getValue());
            }
        } else if (journal != null) {
            for (int position = 0; position < SECTION_VOLUME; position++) {
                PreObjectMatterCell cell = journal.get(position & 15, (position >> 4) & 15, position >> 8);
                if (cell != null) {
                    restoreOriginals(section, position, cell);
                }
            }
        }
        if (hydrology[section] != null && !hydrology[section].empty()) {
            hydrologyPresent = true;
        } else {
            hydrology[section] = null;
        }
    }

    private void restoreOriginals(int section, int position, PreObjectMatterCell cell) {
        if (cell.cavernCaptured() && (caverns[section] != null || cell.cavern() != null)) {
            if (caverns[section] == null) {
                caverns[section] = new Cells<>();
            }
            caverns[section].set(position, cell.cavern());
        }
        if (cell.hydrologyCaptured() && (hydrology[section] != null || cell.hydrology() != null)) {
            if (hydrology[section] == null) {
                hydrology[section] = new Cells<>();
            }
            hydrology[section].set(position, cell.hydrology());
        }
    }

    private static int index(int x, int y, int z) {
        return ((z & 15) << 8) | ((y & 15) << 4) | (x & 15);
    }

    @FunctionalInterface
    public interface CellConsumer {
        void accept(int x, int y, int z, MatterCavern cavern, HydrologyCaveCell hydrology);
    }

    /**
     * The cells of one section as one palette id per position. More than 255 different values are kept as plain references.
     */
    private static final class Cells<T> {
        private static final int IDS = 256;
        private static final byte[] ABSENT = new byte[SECTION_VOLUME];

        private byte[] ids = new byte[SECTION_VOLUME];
        /** The value of each id. Id 0 is an absent cell. */
        private Object[] values = new Object[1];
        private int used = 1;
        private Object[] plain;

        @SuppressWarnings("unchecked")
        private static <T> Cells<T> copy(MatterSlice<T> slice) {
            if (slice == null) {
                return null;
            }
            Cells<T> cells = new Cells<>();
            if (slice instanceof PaletteOrHunk<?> storage && storage.isPalette()
                    && slice.getWidth() == 16 && slice.getHeight() == 16 && slice.getDepth() == 16) {
                Object[] values = ((DataContainer<T>) storage.palette()).copyPresentIds(cells.ids);
                if (values != null) {
                    cells.values = values;
                    cells.used = values.length;
                    return cells.empty() ? null : cells;
                }
            }
            int width = Math.min(16, slice.getWidth());
            int height = Math.min(16, slice.getHeight());
            int depth = Math.min(16, slice.getDepth());
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    for (int z = 0; z < depth; z++) {
                        cells.set(index(x, y, z), slice.get(x, y, z));
                    }
                }
            }
            return cells;
        }

        @SuppressWarnings("unchecked")
        private T get(int position) {
            return (T) (plain == null ? values[ids[position] & 0xFF] : plain[position]);
        }

        private void set(int position, T value) {
            if (plain == null) {
                int id = id(value);
                if (id < IDS) {
                    ids[position] = (byte) id;
                    return;
                }
                spill();
            }
            plain[position] = value;
        }

        private int id(T value) {
            if (value == null) {
                return 0;
            }
            for (int id = used - 1; id > 0; id--) {
                if (values[id] == value) {
                    return id;
                }
            }
            if (used < IDS) {
                if (used == values.length) {
                    values = Arrays.copyOf(values, Math.min(IDS, values.length * 2));
                }
                values[used] = value;
                return used++;
            }
            return IDS;
        }

        private void spill() {
            Object[] cells = new Object[SECTION_VOLUME];
            for (int position = 0; position < SECTION_VOLUME; position++) {
                cells[position] = values[ids[position] & 0xFF];
            }
            plain = cells;
            ids = null;
            values = null;
        }

        private boolean empty() {
            if (plain == null) {
                return Arrays.equals(ids, ABSENT);
            }
            for (Object cell : plain) {
                if (cell != null) {
                    return false;
                }
            }
            return true;
        }

        @SuppressWarnings("unchecked")
        private long retainedBytes(ToLongFunction<T> weigher) {
            long bytes = HeapBytes.object(HeapBytes.references(3L) + Integer.BYTES) + HeapBytes.of(ids) + HeapBytes.of(values) + HeapBytes.of(plain);
            for (Object value : plain == null ? values : plain) {
                if (value != null) {
                    bytes += weigher.applyAsLong((T) value);
                }
            }
            return bytes;
        }
    }
}
