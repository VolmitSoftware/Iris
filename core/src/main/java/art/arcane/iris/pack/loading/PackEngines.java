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

package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.runtime.Engine;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/** The engines generating from one pack, dropping closed ones as it is read. */
final class PackEngines {
    private final List<Engine> engines = new ArrayList<>();
    private volatile Engine soleEngine;

    /** Drops closed engines and returns how many it dropped. */
    int removeClosed() {
        synchronized (engines) {
            int previousSize = engines.size();
            removeClosedEngines();
            refreshSoleEngine();
            return previousSize - engines.size();
        }
    }

    /** The only live engine, or null when there are none or several. */
    Engine sole() {
        // Every noise sample of a thread without a generation context lands here, so the sole
        // engine is answered from a snapshot; the registry lock is only taken to refresh it.
        Engine sole = soleEngine;
        if (sole != null && !sole.isClosed()) {
            return sole;
        }
        synchronized (engines) {
            removeClosedEngines();
            refreshSoleEngine();
            return soleEngine;
        }
    }

    List<Engine> live() {
        synchronized (engines) {
            removeClosedEngines();
            return List.copyOf(engines);
        }
    }

    /** Adds the engine and returns whether it was not registered yet. */
    boolean register(Engine engine) {
        Objects.requireNonNull(engine, "engine");
        synchronized (engines) {
            for (Engine registeredEngine : engines) {
                if (registeredEngine == engine) {
                    return false;
                }
            }
            engines.add(engine);
            refreshSoleEngine();
            return true;
        }
    }

    /** Removes the engine, running whenEmpty under the registry lock once no engine remains. */
    void unregister(Engine engine, Runnable whenEmpty) {
        synchronized (engines) {
            Iterator<Engine> iterator = engines.iterator();
            while (iterator.hasNext()) {
                if (iterator.next() == engine) {
                    iterator.remove();
                    break;
                }
            }
            if (engines.isEmpty()) {
                whenEmpty.run();
            }
            refreshSoleEngine();
        }
    }

    void clear() {
        synchronized (engines) {
            engines.clear();
            refreshSoleEngine();
        }
    }

    /** Must be called with the engines lock held after every change to the registry. */
    private void refreshSoleEngine() {
        soleEngine = engines.size() == 1 ? engines.get(0) : null;
    }

    private void removeClosedEngines() {
        Iterator<Engine> iterator = engines.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().isClosed()) {
                iterator.remove();
            }
        }
    }
}
