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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionException;

/** Turns failures from modded chunk stages and data queries into the exceptions Minecraft sees. */
final class ModdedGenerationFailures {
    private ModdedGenerationFailures() {
    }

    static RuntimeException chunk(Engine current, int chunkX, int chunkZ, Throwable failure) {
        if (failure instanceof GenerationSessionException session && (current.isClosing() || session.isExpectedTeardown())) {
            ModdedIrisLog.debug("Iris chunk {},{} skipped: engine sealed for hotload/teardown", chunkX, chunkZ);
            return new IllegalStateException("Iris chunk generation was rejected during an engine transition.", failure);
        }
        ModdedIrisLog.error("Iris failed to generate chunk {},{}", chunkX, chunkZ, failure);
        return new IllegalStateException("Iris generation failed for chunk " + chunkX + "," + chunkZ, failure);
    }

    static RuntimeException query(String operation, Throwable failure) {
        if (failure instanceof GenerationSessionException) {
            return new IllegalStateException("Iris " + operation + " query could not acquire its engine runtime.", failure);
        }
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Iris " + operation + " query failed.", failure);
    }
}
