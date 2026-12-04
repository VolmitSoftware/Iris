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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformSource;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * What an engine runs on: the settings, the platform adapter and the adapter's collaborators.
 * <p>
 * The composition root that builds an engine hands it one of these, and the engine passes the parts its collaborators
 * need down to them. Every part is read on use: settings can be reloaded and the platform unbound while an engine
 * lives, so a holder that needs the current value asks again instead of keeping the first answer.
 */
public record EngineEnvironment(Supplier<IrisSettings> settings, PlatformSource platform, EngineServices services) {
    public EngineEnvironment {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(services, "services");
    }

    private static final String BIOME_BUFFET_PLATFORM = "bukkit";

    public IrisSettings currentSettings() {
        return settings.get();
    }

    /** Whether a Studio world here lays its biomes out as a walkable buffet; only the Bukkit adapter renders one. */
    public boolean laysOutStudioBiomeBuffet() {
        return laysOutStudioBiomeBuffet(platform.get());
    }

    static boolean laysOutStudioBiomeBuffet(IrisPlatform platform) {
        return BIOME_BUFFET_PLATFORM.equals(platform.platformName());
    }
}
