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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.iris.studio.render.IrisRenderer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * What the map window draws, for the Studio data archive.
 */
public final class StudioMapOptions {
    private StudioMapOptions() {
    }

    public static JsonArray tileTypes() {
        JsonArray types = new JsonArray();
        for (TileType type : TileType.values()) {
            JsonObject described = new JsonObject();
            described.addProperty("id", type.name());
            for (MapView view : MapView.values()) {
                if (view.renderType() == type) {
                    described.addProperty("label", view.label());
                    described.addProperty("description", view.description());
                    described.addProperty("group", view.group().label());
                }
            }
            types.add(described);
        }
        return types;
    }

    public static JsonArray hydrologyFeatures() {
        JsonArray features = new JsonArray();
        for (HydrologyFeatureType type : HydrologyFeatureType.values()) {
            JsonObject described = new JsonObject();
            described.addProperty("id", type.key());
            described.addProperty("code", type.code());
            described.addProperty("color", color(IrisRenderer.hydrologyFeatureColor(type)));
            described.addProperty("mapped", IrisRenderer.mapWaterTypes().contains(type));
            features.add(described);
        }
        return features;
    }

    public static JsonArray noisePalettes() {
        JsonArray palettes = new JsonArray();
        for (NoisePalette palette : NoisePalette.values()) {
            JsonArray stops = new JsonArray();
            for (int stop : palette.stops()) {
                stops.add(color(stop));
            }
            JsonObject described = new JsonObject();
            described.addProperty("id", palette.name());
            described.addProperty("label", palette.label());
            described.addProperty("minimum", palette.minimum());
            described.addProperty("maximum", palette.maximum());
            described.add("stops", stops);
            described.addProperty("invalid", color(NoisePalette.INVALID_COLOR));
            palettes.add(described);
        }
        return palettes;
    }

    private static String color(int rgb) {
        return String.format("#%06x", rgb & 0xFFFFFF);
    }
}
