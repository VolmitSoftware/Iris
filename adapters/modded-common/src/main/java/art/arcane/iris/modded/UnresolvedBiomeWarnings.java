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


package art.arcane.iris.modded;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers which unresolved biome keys were already reported, so each is logged once per pack. */
final class UnresolvedBiomeWarnings {
    private static final int MAX_REMEMBERED_KEYS = 256;

    private final Set<String> warnedKeys = ConcurrentHashMap.newKeySet();

    /** True the first time a key is seen; the memory is dropped once it outgrows its bound. */
    boolean firstSighting(String key) {
        if (!warnedKeys.add(key)) {
            return false;
        }
        if (warnedKeys.size() > MAX_REMEMBERED_KEYS) {
            warnedKeys.clear();
        }
        return true;
    }

    void reset() {
        warnedKeys.clear();
    }
}
