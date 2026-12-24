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

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** The browser has one thread and no variable handles, so a map is enough. */
public final class RuntimeTable<C, R> {
    private final Function<C, R> builder;
    private final Map<C, R> entries = new IdentityHashMap<>();

    public RuntimeTable(Function<C, R> builder) {
        this.builder = Objects.requireNonNull(builder, "runtime builder");
    }

    public R get(C config) {
        R existing = entries.get(Objects.requireNonNull(config, "pack object"));
        if (existing != null) {
            return existing;
        }
        R built = Objects.requireNonNull(builder.apply(config), "runtime object");
        // The builder may have asked for the same object.
        R raced = entries.putIfAbsent(config, built);
        return raced != null ? raced : built;
    }
}
