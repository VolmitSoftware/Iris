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

/** Hotloading, recycling and closing an engine, and the generation sessions it admits work through. */
public interface EngineLifecycleControl {
    void hotloadSilently();

    void hotloadComplex();

    void recycle();

    void close();

    boolean isClosed();

    default boolean isClosing() {
        return isClosed();
    }

    default boolean isShuttingDown() {
        return isClosed() || isClosing();
    }

    default GenerationSessionManager getGenerationSessions() {
        return null;
    }

    GenerationSessionLease acquireGenerationLease(String operation) throws GenerationSessionException;

    default long getGenerationSessionId() {
        GenerationSessionManager generationSessions = getGenerationSessions();
        return generationSessions == null ? 0L : generationSessions.currentSessionId();
    }
}
