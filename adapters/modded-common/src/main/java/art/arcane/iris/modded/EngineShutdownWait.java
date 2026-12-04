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

/** Waits out an engine's transient close seal before a generator binds to it again. */
final class EngineShutdownWait {
    private static final long SEAL_WAIT_MS = 30_000L;
    private static final long SEAL_POLL_MS = 10L;

    private EngineShutdownWait() {
    }

    static void requireCompleted(Engine current, String dimensionKey) {
        if (current == null || !current.isClosing() || current.isClosed()) {
            return;
        }
        // closing && !closed is usually a TRANSIENT seal: hotloadComplex/hotloadSilently set closing while
        // they swap the runtime and clear it on completion. Wait the transition out instead of crashing the
        // chunk pipeline; only a seal that never resolves is a genuine incomplete shutdown.
        long deadline = System.currentTimeMillis() + SEAL_WAIT_MS;
        while (System.currentTimeMillis() < deadline && !current.hasFailed()) {
            if (current.isClosed() || !current.isClosing()) {
                return;
            }
            try {
                Thread.sleep(SEAL_POLL_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("Iris generator '" + dimensionKey
                + "' cannot bind while its previous engine shutdown remains incomplete"
                + (current.hasFailed() ? " (engine failed)" : " (waited 30s)"));
    }
}
