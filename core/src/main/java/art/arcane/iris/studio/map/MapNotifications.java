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

package art.arcane.iris.studio.map;

import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Short messages the map canvas shows for a moment, in the order they were posted. */
final class MapNotifications {
    private static final long VISIBLE_MILLIS = 2_500L;

    private final Map<String, Long> expiries = new LinkedHashMap<>();

    void post(String message, long nowMillis) {
        expiries.put(message, nowMillis + VISIBLE_MILLIS);
    }

    /** Drops the messages that have been shown long enough; true when any went. */
    boolean expire(long nowMillis) {
        boolean changed = false;
        Iterator<Map.Entry<String, Long>> iterator = expiries.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue() <= nowMillis) {
                iterator.remove();
                changed = true;
            }
        }
        return changed;
    }

    Collection<String> messages() {
        return Collections.unmodifiableSet(expiries.keySet());
    }
}
