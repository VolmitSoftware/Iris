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

package art.arcane.iris.platform.bukkit.nms;

import java.util.concurrent.ConcurrentHashMap;

/** Biome holders memoized per engine runtime and packed quart key; the first published holder wins. */
final class RuntimeBiomeMemo<H> {
    private static final int MAX_ENTRIES = 262144;

    private final ConcurrentHashMap<Key, H> entries = new ConcurrentHashMap<>();

    H get(int runtimeId, long coordinateKey) {
        return entries.get(new Key(runtimeId, coordinateKey));
    }

    /** Returns the holder already published for the key, or publishes this one and drops the memo once it overflows. */
    H publish(int runtimeId, long coordinateKey, H resolved, boolean trimAllowed) {
        H existing = entries.putIfAbsent(new Key(runtimeId, coordinateKey), resolved);
        if (existing != null) {
            return existing;
        }
        if (trimAllowed && entries.size() > MAX_ENTRIES) {
            entries.clear();
        }
        return resolved;
    }

    void evictRuntime(int runtimeId) {
        entries.keySet().removeIf(key -> key.runtimeId() == runtimeId);
    }

    private record Key(int runtimeId, long coordinateKey) {
    }
}
