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

package art.arcane.iris.spi;

import java.util.function.Function;

/**
 * Lets a failure caught as {@link Throwable} leave a method that declares no checked exceptions without changing what
 * callers can catch: unchecked exceptions and {@link Error}s pass through as they are, and only a checked exception is
 * wrapped.
 */
public final class FailurePropagation {
    private FailurePropagation() {
    }

    /**
     * {@code failure} itself when it is a {@link RuntimeException}, or {@code wrapChecked} applied to it when it is
     * checked. An {@link Error} is thrown from here unchanged. Callers write {@code throw unchecked(...)}.
     */
    public static RuntimeException unchecked(Throwable failure, Function<Throwable, RuntimeException> wrapChecked) {
        if (failure instanceof RuntimeException runtimeFailure) {
            return runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return wrapChecked.apply(failure);
    }
}
