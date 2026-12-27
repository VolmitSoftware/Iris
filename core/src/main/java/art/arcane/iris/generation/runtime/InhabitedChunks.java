/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.volmlib.util.math.Position2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The loaded chunks that have the inhabitants the pack puts into a chunk once. */
public final class InhabitedChunks {
    private final Set<Long> inhabited = ConcurrentHashMap.newKeySet();

    public boolean contains(int chunkX, int chunkZ) {
        return inhabited.contains(Cache.key(chunkX, chunkZ));
    }

    public void add(int chunkX, int chunkZ) {
        inhabited.add(Cache.key(chunkX, chunkZ));
    }

    public void remove(int chunkX, int chunkZ) {
        inhabited.remove(Cache.key(chunkX, chunkZ));
    }

    public void clear() {
        inhabited.clear();
    }

    /** Forgets the others. The chunk itself still knows, and is asked once it is loaded again. */
    public void keepLoaded(Collection<Position2> loaded) {
        Set<Long> keys = new HashSet<>(loaded.size() * 2);
        for (Position2 chunk : loaded) {
            keys.add(Cache.key(chunk.getX(), chunk.getZ()));
        }
        inhabited.retainAll(keys);
    }

    /** Those that still wait for their inhabitants. */
    public List<Position2> waiting(Collection<Position2> loaded) {
        List<Position2> waiting = new ArrayList<>();
        for (Position2 chunk : loaded) {
            if (!contains(chunk.getX(), chunk.getZ())) {
                waiting.add(chunk);
            }
        }
        return waiting;
    }

    public static List<Position2> nearest(Collection<Position2> chunks, int centerX, int centerZ, int limit) {
        List<Position2> ordered = new ArrayList<>(chunks);
        ordered.sort(Comparator.comparingLong(chunk -> {
            long distanceX = (long) chunk.getX() - centerX;
            long distanceZ = (long) chunk.getZ() - centerZ;
            return distanceX * distanceX + distanceZ * distanceZ;
        }));
        return ordered.size() > limit ? ordered.subList(0, limit) : ordered;
    }
}
