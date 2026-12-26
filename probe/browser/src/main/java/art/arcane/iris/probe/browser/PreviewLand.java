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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackMeta;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.pack.PackVersions;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The land of a dimension in one text file, as Studio writes it for a preview:
 * <pre>
 * {"packs": [{"name": "Hills", "meta": "text of pack.mcmeta", "files": {"data/hills/worldgen/noise/a.json": "text"}}]}
 * </pre>
 * The lowest pack comes first. The files of a mod have {@code "game": "1.21.1"} in place of the meta, or neither when
 * nobody knows the version.
 */
public final class PreviewLand {
    static final String FOLDER = "land/";
    private static final String SUFFIX = ".land";

    private PreviewLand() {
    }

    /** Where the pack folder of a preview has the land of a dimension. */
    public static String path(String dimension) {
        return FOLDER + DataFiles.fullId(dimension).replace(':', '/') + SUFFIX;
    }

    /** What a preview says about a dimension without that file. */
    public static String missing(String dimension) {
        return "There is no land of " + dimension;
    }

    public static DataFiles read(String dimension, String text) {
        List<PackFiles> packs = new ArrayList<>();
        try {
            for (Json pack : Json.parse(text).need("packs").elements()) {
                packs.add(pack(pack));
            }
        } catch (IllegalArgumentException error) {
            throw new DatapackException("The land of " + dimension + " cannot be read: " + error.getMessage(), error);
        }
        return new PackStack(packs);
    }

    private static PackFiles pack(Json pack) {
        String name = pack.need("name").asString();
        Map<String, byte[]> files = new HashMap<>();
        pack.need("files").members().forEach((path, text) -> files.put(path, text.asString().getBytes(StandardCharsets.UTF_8)));
        if (pack.has("meta")) {
            PackMeta meta = PackMeta.read(name, pack.get("meta").asString());
            return new PackFiles(name, meta.format(), meta.filter(), files);
        }
        return PackFiles.of(name, PackVersions.format(pack.has("game") ? pack.get("game").asString() : null, files), files);
    }
}
