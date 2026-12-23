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

package art.arcane.iris.pack;

import art.arcane.iris.generation.decoration.IrisWallBand;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class PackBiomeLayerValidator {
    private PackBiomeLayerValidator() {
    }

    static List<String> validateLayers(File biomesFolder) {
        List<String> blockingErrors = new ArrayList<>();
        if (biomesFolder == null || !biomesFolder.isDirectory()) {
            return blockingErrors;
        }

        List<File> biomeFiles = PackValidationIo.listJsonRecursive(biomesFolder);
        biomeFiles.sort(Comparator.comparing(File::getPath));
        for (File biomeFile : biomeFiles) {
            String biomeKey = PackValidationIo.deriveKey(biomesFolder, biomeFile);
            JSONObject biome = PackValidationIo.readJson(biomeFile);
            if (biome == null) {
                continue;
            }

            validateLayerArray(biome, "layers", biomeKey, blockingErrors);
            validateLayerArray(biome, "caveCeilingLayers", biomeKey, blockingErrors);
        }
        return blockingErrors;
    }

    static List<String> validateDecoratorPalettes(File biomesFolder, File decoratorSnippetsFolder) {
        List<String> blockingErrors = new ArrayList<>();
        if (biomesFolder != null && biomesFolder.isDirectory()) {
            List<File> biomeFiles = PackValidationIo.listJsonRecursive(biomesFolder);
            biomeFiles.sort(Comparator.comparing(File::getPath));
            for (File biomeFile : biomeFiles) {
                String biomeKey = PackValidationIo.deriveKey(biomesFolder, biomeFile);
                JSONObject biome = PackValidationIo.readJson(biomeFile);
                if (biome == null || !biome.has("decorators") || biome.isNull("decorators")) {
                    continue;
                }
                JSONArray decorators = biome.optJSONArray("decorators");
                if (decorators == null) {
                    blockingErrors.add("Biome '" + biomeKey + "' decorators must be an array.");
                    continue;
                }
                validateDecoratorArray(decorators, "Biome '" + biomeKey + "' decorators", blockingErrors);
            }
        }

        if (decoratorSnippetsFolder != null && decoratorSnippetsFolder.isDirectory()) {
            List<File> snippetFiles = PackValidationIo.listJsonRecursive(decoratorSnippetsFolder);
            snippetFiles.sort(Comparator.comparing(File::getPath));
            for (File snippetFile : snippetFiles) {
                String snippetKey = PackValidationIo.deriveKey(decoratorSnippetsFolder, snippetFile);
                JSONObject snippet = PackValidationIo.readJson(snippetFile);
                if (snippet != null) {
                    validateDecorator(snippet, "Decorator snippet '" + snippetKey + "'", blockingErrors);
                }
            }
        }
        return blockingErrors;
    }

    private static void validateDecoratorArray(JSONArray decorators, String path, List<String> blockingErrors) {
        for (int index = 0; index < decorators.length(); index++) {
            Object rawDecorator = decorators.opt(index);
            if (rawDecorator instanceof String) {
                continue;
            }
            if (!(rawDecorator instanceof JSONObject decorator)) {
                blockingErrors.add(path + "[" + index + "] must be an object or snippet reference.");
                continue;
            }
            validateDecorator(decorator, path + "[" + index + "]", blockingErrors);
        }
    }

    private static void validateDecorator(JSONObject decorator, String path, List<String> blockingErrors) {
        JSONArray palette = decorator.optJSONArray("palette");
        if (palette == null || palette.length() == 0) {
            blockingErrors.add(path + " must declare a non-empty palette.");
        }
        PackJsonFieldChecks.validateOptionalHeadroom(path, decorator, blockingErrors);
        validateWallBand(path + ".wallBand", decorator, blockingErrors);
    }

    private static void validateWallBand(String path, JSONObject decorator, List<String> blockingErrors) {
        if (!decorator.has("wallBand") || decorator.opt("wallBand") == JSONObject.NULL) {
            return;
        }
        JSONObject band = decorator.optJSONObject("wallBand");
        if (band == null) {
            blockingErrors.add(path + " must be an object.");
            return;
        }
        PackJsonFieldChecks.validateOptionalDoubleRange(path, band, "from", 0D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalDoubleRange(path, band, "to", 0D, 1D, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, band, "floorGap", 0, IrisWallBand.MAX_GAP, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, band, "ceilingGap", 0, IrisWallBand.MAX_GAP, blockingErrors);
        if (band.opt("from") instanceof Number from && band.opt("to") instanceof Number to && from.doubleValue() > to.doubleValue()) {
            blockingErrors.add(path + ".from must not exceed wallBand.to.");
        }
    }

    private static void validateLayerArray(JSONObject biome, String field, String biomeKey,
                                       List<String> blockingErrors) {
        if (!biome.has(field)) {
            return;
        }

        JSONArray array = biome.optJSONArray(field);
        if (array == null) {
            blockingErrors.add("Biome '" + biomeKey + "' " + field + " must be an array.");
            return;
        }
        for (int index = 0; index < array.length(); index++) {
            Object layer = array.opt(index);
            if (!(layer instanceof JSONObject) && !(layer instanceof String)) {
                blockingErrors.add("Biome '" + biomeKey + "' " + field + "[" + index
                        + "] must be an object or snippet reference.");
            }
        }
    }
}
