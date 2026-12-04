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

package art.arcane.iris.platform.generation;

import art.arcane.volmlib.nativelib.terrain.NativeGenerationScope;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

public final class GenerationStagePermit implements NativeGenerationScope {
    private static final GenerationStagePermit NOOP = new GenerationStagePermit(null);

    private final Semaphore permits;
    private final AtomicBoolean released;

    GenerationStagePermit(@Nullable Semaphore permits) {
        this.permits = permits;
        this.released = new AtomicBoolean(permits == null);
    }

    public static GenerationStagePermit noop() {
        return NOOP;
    }

    @Override
    public void close() {
        if (permits != null && released.compareAndSet(false, true)) {
            permits.release();
        }
    }
}
