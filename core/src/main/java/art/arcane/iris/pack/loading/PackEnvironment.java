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

package art.arcane.iris.pack.loading;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformSource;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * What a pack and its loaders read from the running process: the live settings, the platform binding and the
 * preservation registry. Each is read on use, so a pack follows settings reloads and platform rebinds.
 *
 * @param preservation returns the installed registry, or null once the adapter has withdrawn it at shutdown
 */
public record PackEnvironment(Supplier<IrisSettings> settings, PlatformSource platform,
                              Supplier<PreservationRegistry> preservation) {
    public PackEnvironment {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(preservation, "preservation");
    }

    public static PackEnvironment live() {
        return new PackEnvironment(IrisSettings::get, IrisPlatforms.live(),
                () -> IrisServices.getOrNull(PreservationRegistry.class));
    }

    public IrisSettings currentSettings() {
        return settings.get();
    }

    public PreservationRegistry preservationOrNull() {
        return preservation.get();
    }

    public PreservationRegistry requirePreservation() {
        PreservationRegistry registry = preservation.get();
        if (registry == null) {
            throw new IllegalStateException("No Iris service registered for " + PreservationRegistry.class.getName());
        }
        return registry;
    }
}
