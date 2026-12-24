/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe.browser;

import art.arcane.volmlib.util.cache.FloatCache;
import art.arcane.volmlib.util.noise.CNG;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The square that Iris bakes for a style with a cache size, computed where it is read: it can have 67 million cells.
 * Several threads can read it.
 */
final class TiledCache extends FloatCache {
    private static final int TILE_BITS = 6;
    private static final int TILE = 1 << TILE_BITS;

    private final CNG noise;
    private final int size;
    private final int tilesAcross;
    private final AtomicReferenceArray<float[]> tiles;
    private volatile Thread baking;

    TiledCache(CNG noise, int size) {
        super(size, 0);
        this.noise = noise;
        this.size = size;
        this.tilesAcross = (size + TILE - 1) >> TILE_BITS;
        this.tiles = new AtomicReferenceArray<>(tilesAcross * tilesAcross);
    }

    /** 0 for the thread that bakes, which so gets the noise itself. */
    @Override
    public int getHeight() {
        return baking == Thread.currentThread() ? 0 : size;
    }

    @Override
    public Float get(int index) {
        int x = index % size;
        int z = index / size;
        int number = (z >> TILE_BITS) * tilesAcross + (x >> TILE_BITS);
        float[] tile = tiles.getAcquire(number);
        if (tile == null) {
            tile = bake(number, x >> TILE_BITS << TILE_BITS, z >> TILE_BITS << TILE_BITS);
        }
        return tile[(z & TILE - 1) << TILE_BITS | x & TILE - 1];
    }

    private synchronized float[] bake(int number, int startX, int startZ) {
        float[] tile = tiles.getAcquire(number);
        if (tile != null) {
            return tile;
        }
        tile = new float[TILE * TILE];
        baking = Thread.currentThread();
        try {
            for (int z = 0; z < TILE; z++) {
                for (int x = 0; x < TILE; x++) {
                    tile[z << TILE_BITS | x] = (float) noise.noise(startX + x, startZ + z);
                }
            }
        } finally {
            baking = null;
        }
        tiles.setRelease(number, tile);
        return tile;
    }
}
