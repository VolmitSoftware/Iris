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

import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.land.SampleHills;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Set;

/** The text that Studio writes for the land of {@link SampleHills}. */
public final class SampleLandFile {
    public static final String PATH = PreviewLand.path(SampleHills.DIMENSION);

    private SampleLandFile() {
    }

    public static String text() {
        JsonObject files = new JsonObject();
        DataFiles hills = new Recorder(new SampleHills(), files);
        LandDimension dimension = LandDimension.load(hills, SampleHills.DIMENSION, LandDimension.NORMAL, 0L);
        LandBiomes.of(dimension, hills);
        dimension.generator().chunk(0, 0);
        JsonObject pack = new JsonObject();
        pack.addProperty("name", "Sample");
        pack.addProperty("meta", "{\"pack\": {\"description\": \"\", \"pack_format\": 129}}");
        pack.add("files", files);
        JsonArray packs = new JsonArray();
        packs.add(pack);
        JsonObject land = new JsonObject();
        land.add("packs", packs);
        return land.toString();
    }

    /** Writes down every file that a dimension asks for. */
    private record Recorder(DataFiles source, JsonObject files) implements DataFiles {
        @Override
        public DataFile find(String registry, String id) {
            DataFile file = source.find(registry, id);
            if (file != null) {
                files.addProperty(path(registry, id), file.json().toString());
            }
            return file;
        }

        @Override
        public Set<String> ids(String registry) {
            return source.ids(registry);
        }

        @Override
        public Set<String> tag(String registry, String id) {
            Set<String> tag = source.tag(registry, id);
            JsonArray values = new JsonArray();
            tag.forEach(values::add);
            JsonObject file = new JsonObject();
            file.add("values", values);
            files.addProperty(path("tags/" + registry, id), file.toString());
            return tag;
        }

        private static String path(String registry, String id) {
            String full = DataFiles.fullId(id);
            int colon = full.indexOf(':');
            return "data/" + full.substring(0, colon) + '/' + registry + '/' + full.substring(colon + 1) + ".json";
        }
    }
}
