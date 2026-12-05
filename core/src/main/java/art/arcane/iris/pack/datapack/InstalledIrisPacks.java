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

import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.PlatformSource;

import java.io.File;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Every Iris pack the server can generate from: the workspace packs that hold at least one dimension, followed by
 * the packs of the loaded Iris worlds.
 */
public final class InstalledIrisPacks {
    private final PlatformSource platform;
    private final Supplier<Stream<IrisData>> worldPacks;

    public InstalledIrisPacks(PlatformSource platform, Supplier<Stream<IrisData>> worldPacks) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.worldPacks = Objects.requireNonNull(worldPacks, "worldPacks");
    }

    public Stream<IrisData> all() {
        Stream<File> workspacePacks = PackDirectoryResolver.listVisiblePackDirectories(platform.get().packsFolder()).stream();
        return Stream.concat(workspacePacks
                .filter(InstalledIrisPacks::hasDimensions)
                .map(IrisData::get), worldPacks.get());
    }

    private static boolean hasDimensions(File pack) {
        File[] content = new File(pack, "dimensions").listFiles();
        return content != null && content.length > 0;
    }
}
