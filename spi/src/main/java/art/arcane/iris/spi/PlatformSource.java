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

import java.util.Objects;

/**
 * Where a component reads the platform adapter from.
 * <p>
 * The adapter is bound during startup and unbound at shutdown, and some code runs on either side of that window.
 * A holder therefore keeps the source and asks it on each use rather than keeping the adapter it saw first.
 */
@FunctionalInterface
public interface PlatformSource {
    /**
     * The platform bound right now, or null outside the adapter's lifetime.
     */
    IrisPlatform getOrNull();

    default boolean isBound() {
        return getOrNull() != null;
    }

    /**
     * The platform bound right now. Never returns null.
     *
     * @throws IllegalStateException if no platform is bound
     */
    default IrisPlatform get() {
        IrisPlatform bound = getOrNull();
        if (bound == null) {
            throw new IllegalStateException("No Iris platform is bound");
        }
        return bound;
    }

    /**
     * A source that always answers {@code platform}, for code that owns its platform outright.
     */
    static PlatformSource of(IrisPlatform platform) {
        Objects.requireNonNull(platform, "platform");
        return () -> platform;
    }
}
