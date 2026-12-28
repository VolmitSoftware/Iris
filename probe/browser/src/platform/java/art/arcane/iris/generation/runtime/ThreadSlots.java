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

package art.arcane.iris.generation.runtime;

import java.util.Objects;
import java.util.function.Supplier;

/** A browser worker has one thread, so there is one value. */
public final class ThreadSlots<T> {
    private final Supplier<T> factory;
    private T value;

    public ThreadSlots(Supplier<T> factory) {
        this.factory = Objects.requireNonNull(factory, "thread value factory");
    }

    public T get() {
        if (value == null) {
            value = factory.get();
        }
        return value;
    }

    public void remove() {
        value = null;
    }
}
