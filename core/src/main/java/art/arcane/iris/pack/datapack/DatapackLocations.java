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

import art.arcane.iris.spi.PlatformSource;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Where the datapack code reads and writes: the Iris data folder of the bound platform and the datapack folders of
 * the server's level. Both are asked on each use, so a rebind or a moved level root is seen right away.
 */
public final class DatapackLocations {
    private static final String DATAPACKS = "datapacks";
    private static final String STAGING = "staging";
    private static final String LOCAL_IMPORTS = "imports";
    private static final String CACHE = "cache";
    private static final String IRIS_DATAPACK = "iris";

    private final PlatformSource platform;
    private final Supplier<File> levelRoot;

    public DatapackLocations(PlatformSource platform, Supplier<File> levelRoot) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.levelRoot = Objects.requireNonNull(levelRoot, "levelRoot");
    }

    public File dataFolder() {
        return platform.get().dataFolder();
    }

    /** The Iris-managed datapack store: manifest, download cache, staging and transactions. */
    public File managedRoot() {
        return platform.get().dataFolder(DATAPACKS);
    }

    public File stagingRootIfPresent() {
        return platform.get().dataFolderNoCreate(DATAPACKS, STAGING);
    }

    public File localImportDirectory() {
        return platform.get().dataFolder(DATAPACKS, LOCAL_IMPORTS);
    }

    public File cacheFile(String name) {
        return new File(platform.get().dataFolder(CACHE), name);
    }

    public File levelRoot() {
        return levelRoot.get();
    }

    public KList<File> worldDatapackFolders() {
        return new KList<File>().qadd(new File(levelRoot(), DATAPACKS));
    }

    public KList<File> irisDatapackRoots() {
        KList<File> roots = new KList<>();
        for (File datapacksFolder : worldDatapackFolders()) {
            roots.add(new File(datapacksFolder, IRIS_DATAPACK));
        }
        return roots;
    }
}
