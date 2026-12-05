/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.pack.datapack;

/**
 * Restarts the server once its lifecycle work has quiesced, for changes that only take effect on a fresh start.
 * World creation stays locked from the call until the restart.
 */
@FunctionalInterface
public interface ServerRestart {
    String NEW_DATAPACK_ENTRIES = "New data pack entries have been installed in Iris.";

    void restart(String reason);

    default void restart() {
        restart(NEW_DATAPACK_ENTRIES);
    }
}
