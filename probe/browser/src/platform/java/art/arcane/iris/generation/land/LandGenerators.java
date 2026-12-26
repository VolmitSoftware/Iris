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

package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.function.Function;

/** Keeps one generator, because a worker of the browser has one thread. */
final class LandGenerators implements AutoCloseable {
    private final LandDimension source;
    private LandGenerator waiting;

    LandGenerators(LandDimension source, MemoryBudget budget) {
        this.source = source;
    }

    /** A generator that failed is not used again, because it can hold half of a chunk. */
    <T> T use(Function<LandGenerator, T> work) {
        LandGenerator generator = waiting == null ? source.generator() : waiting;
        waiting = null;
        T made = work.apply(generator);
        waiting = generator;
        return made;
    }

    @Override
    public void close() {
        waiting = null;
    }
}
