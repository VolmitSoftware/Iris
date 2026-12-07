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

package art.arcane.iris.pack.datapack;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.iris.world.lifecycle.IrisGeneratorBindingSource;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * What the datapack services read from the running process: the live settings, the bound platform, where datapacks
 * live, which Iris packs are installed, which Iris generators the server binds to the level, which worldgen entries
 * the server registered and the Minecraft version the server reports. Every part is asked on each use.
 */
public record DatapackEnvironment(
        Supplier<IrisSettings> settings,
        PlatformSource platform,
        DatapackLocations locations,
        InstalledIrisPacks packs,
        IrisGeneratorBindingSource generatorBindings,
        ServerWorldgenRegistry worldgenRegistry,
        Supplier<String> serverMinecraftVersion
) {
    public DatapackEnvironment {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(locations, "locations");
        Objects.requireNonNull(packs, "packs");
        Objects.requireNonNull(generatorBindings, "generatorBindings");
        Objects.requireNonNull(worldgenRegistry, "worldgenRegistry");
        Objects.requireNonNull(serverMinecraftVersion, "serverMinecraftVersion");
    }

    IrisSettings.IrisSettingsGeneral general() {
        return settings.get().getGeneral();
    }
}
