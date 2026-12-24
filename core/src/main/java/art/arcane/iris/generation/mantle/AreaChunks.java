package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.cache.CacheKey;
import it.unimi.dsi.fastutil.longs.LongIterator;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

/** Every chunk of some areas once, area by area in the order they come. */
final class AreaChunks implements LongIterator {
    private final List<ChunkArea> areas = new ArrayList<>();
    private int current;
    private int chunkX;
    private int chunkZ;

    AreaChunks(List<ChunkArea> areas) {
        for (ChunkArea area : areas) {
            if (!isCovered(area)) {
                this.areas.add(area);
            }
        }
        if (!this.areas.isEmpty()) {
            enter(this.areas.getFirst());
        }
    }

    @Override
    public boolean hasNext() {
        return current < areas.size();
    }

    @Override
    public long nextLong() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        long chunk = CacheKey.key(chunkX, chunkZ);
        do {
            step();
        } while (hasNext() && wasInEarlierArea());
        return chunk;
    }

    private void enter(ChunkArea area) {
        chunkX = area.minX();
        chunkZ = area.minZ();
    }

    private void step() {
        ChunkArea area = areas.get(current);
        if (++chunkZ <= area.maxZ()) {
            return;
        }
        chunkZ = area.minZ();
        if (++chunkX > area.maxX() && ++current < areas.size()) {
            enter(areas.get(current));
        }
    }

    private boolean wasInEarlierArea() {
        for (int index = 0; index < current; index++) {
            if (areas.get(index).contains(chunkX, chunkZ)) {
                return true;
            }
        }
        return false;
    }

    private boolean isCovered(ChunkArea area) {
        for (ChunkArea earlier : areas) {
            if (earlier.contains(area)) {
                return true;
            }
        }
        return false;
    }
}
