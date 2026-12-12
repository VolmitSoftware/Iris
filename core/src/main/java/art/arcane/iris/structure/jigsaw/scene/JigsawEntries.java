/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
package art.arcane.iris.structure.jigsaw.scene;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.studio.scene.SceneEntry;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/** The pack's files of one jigsaw resource type, listed and found the way the jigsaw views share. */
final class JigsawEntries<T extends IrisRegistrant> {
    private static final char FOLDER_SEPARATOR = '/';

    private final Class<T> type;
    private final String what;

    /** @param what what one file is called in messages, such as "jigsaw piece" */
    JigsawEntries(Class<T> type, String what) {
        this.type = type;
        this.what = what;
    }

    List<SceneEntry> list(IrisData data, int variants) {
        ResourceLoader<T> loader = data.getLoader(type);
        if (loader == null) {
            return List.of();
        }
        return Arrays.stream(loader.getPossibleKeys()).sorted().map(key -> entryOf(key, variants)).toList();
    }

    /** @throws NoSuchElementException when the pack has no such file, or it does not read */
    T load(IrisData data, String key) {
        ResourceLoader<T> loader = data.getLoader(type);
        T loaded = loader == null ? null : loader.load(key, false);
        if (loaded == null) {
            throw new NoSuchElementException("No " + what + " " + key);
        }
        return loaded;
    }

    Optional<File> fileOf(IrisData data, String key) {
        ResourceLoader<T> loader = data.getLoader(type);
        if (loader == null || !Arrays.asList(loader.getPossibleKeys()).contains(key)) {
            return Optional.empty();
        }
        return Optional.ofNullable(loader.findFile(key));
    }

    static String nameOf(String key) {
        return key.substring(key.lastIndexOf(FOLDER_SEPARATOR) + 1);
    }

    private static SceneEntry entryOf(String key, int variants) {
        int lastSeparator = key.lastIndexOf(FOLDER_SEPARATOR);
        String folder = lastSeparator < 0 ? "" : key.substring(0, lastSeparator);
        return new SceneEntry(key, nameOf(key), folder, variants);
    }
}
