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

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.util.List;
import java.util.function.Predicate;

/** Finds and checks the level an Iris generator instance belongs to. */
final class ModdedGeneratorLevels {
    private ModdedGeneratorLevels() {
    }

    static NativeWorld resolveBound(NativeModdedServer server, List<NativeWorld> snapshot, Predicate<NativeWorld> represents) {
        for (NativeWorld level : snapshot) {
            if (represents.test(level)) {
                return level;
            }
        }
        NativeWorld overworld = server.overworld();
        return overworld != null && represents.test(overworld) ? overworld : null;
    }

    static NativeWorld requirePublished(
            NativeModdedServer server,
            String levelKey,
            String dimensionKey,
            Predicate<NativeWorld> represents
    ) {
        if (server == null) {
            throw new IllegalStateException("Iris generator '" + dimensionKey
                    + "' cannot resolve level '" + levelKey + "': server is unavailable");
        }
        NativeWorld level = server.world(levelKey);
        if (level == null) {
            throw new IllegalStateException("Iris generator '" + dimensionKey
                    + "' has no published NativeWorld for '" + levelKey + "'");
        }
        requireGeneratorLevel(level, levelKey, dimensionKey, represents);
        return level;
    }

    /** A query may wait for the level to bind only off the server thread, which is the thread that binds it. */
    static void requireAwaitableBind(NativeModdedServer server, String dimensionKey, String operation) {
        if (server == null) {
            throw new IllegalStateException("Iris generator '" + dimensionKey + "' cannot answer "
                    + operation + " without an active server");
        }
        if (server.isServerThread()) {
            throw new IllegalStateException("Iris generator '" + dimensionKey + "' cannot answer "
                    + operation + " on the server thread before its NativeWorld is bound");
        }
    }

    static void requireGeneratorLevel(NativeWorld level, String levelKey, String dimensionKey, Predicate<NativeWorld> represents) {
        if (!levelKey.equals(level.name())) {
            throw new IllegalStateException("Iris generator '" + dimensionKey + "' resolved level '"
                    + level.name() + "' while binding '" + levelKey + "'");
        }
        if (!represents.test(level)) {
            throw new IllegalStateException("Published NativeWorld '" + levelKey
                    + "' does not use Iris generator '" + dimensionKey + "'");
        }
    }
}
