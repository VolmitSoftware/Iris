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

package art.arcane.iris.pack;

import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class PackDimensionValidator {
    private static final String BORROWED_DIMENSION_TYPE = "borrowedDimensionType";
    private static final String STYLE_SNIPPET_TYPE = "style";
    private static final String RANGE_SNIPPET_TYPE = "range";
    private static final Pattern RESOURCE_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    static final List<String> REPLACED_BY_LAND = List.of("landBiomes", "seaBiomes", "shoreBiomes", "caveBiomes",
            "caves", "caveProfile", "hydrologyPolicy");
    static final List<String> REFUSED_BESIDE_LAND = List.of("terrainTransform", "dimensionStack", "upperDimension");
    private static final int VANILLA_OVERWORLD_MIN_Y = -64;
    private static final int VANILLA_OVERWORLD_MAX_Y = 320;

    private PackDimensionValidator() {
    }

    static void validateDimensions(File packFolder, File[] dimensionFiles, List<String> blockingErrors, List<String> warnings) {
        File regionsFolder = new File(packFolder, "regions");
        File biomesFolder = new File(packFolder, "biomes");
        File dimensionsFolder = new File(packFolder, PackValidator.DIMENSIONS_FOLDER);
        Set<String> dimensionKeys = new LinkedHashSet<>();
        for (File dimensionFile : dimensionFiles) {
            dimensionKeys.add(PackValidationIo.deriveKey(dimensionsFolder, dimensionFile));
        }

        Map<String, JSONObject> dimensions = new LinkedHashMap<>();
        Map<String, String> regionsWithLand = new HashMap<>();
        for (File dimFile : dimensionFiles) {
            String dimensionKey = PackValidationIo.deriveKey(dimensionsFolder, dimFile);
            JSONObject dimJson;
            try {
                dimJson = PackValidationIo.parseJson(dimFile);
            } catch (Throwable e) {
                blockingErrors.add("Dimension '" + dimensionKey + "' has invalid JSON: " + e.getMessage());
                continue;
            }

            dimensions.put(dimensionKey, dimJson);
            validateImportedStructurePolicy(dimensionKey, dimJson, blockingErrors);
            validateImportedFeatureHeight(packFolder, dimensionKey, dimJson, warnings);
            validateDimensionHeights(packFolder, dimensionKey, dimJson, blockingErrors);
            validateBorrowedDimensionType(dimensionKey, dimJson, borrowedDimensionTypesSupported(), blockingErrors);
            validateSamplingStep(dimensionKey, dimJson, "terrainSamplingStep", 1, blockingErrors);
            validateSamplingStep(dimensionKey, dimJson, "caveDensitySamplingStep", 1, blockingErrors);
            validateSamplingStep(dimensionKey, dimJson, "biomeBoundsSamplingStep", 4, blockingErrors);
            validateWorldBoundary(dimensionKey, dimJson, blockingErrors);
            validateStaticObjects(packFolder, dimensionKey, dimJson, blockingErrors);
            validateObjectScaleFactor(dimensionKey, dimJson, blockingErrors);
            validateDimensionStack(packFolder, dimensionKey, dimJson, dimensionKeys, blockingErrors);
            validateUpperDimension(dimensionKey, dimJson, dimensionKeys, blockingErrors);

            JSONArray regionsArray = dimJson.optJSONArray("regions");
            if (regionsArray == null || regionsArray.length() == 0) {
                blockingErrors.add("Dimension '" + dimensionKey + "' declares no regions.");
                continue;
            }

            int resolvedRegions = 0;
            for (int i = 0; i < regionsArray.length(); i++) {
                String regionKey = PackValidationIo.referenceKey(regionsArray, i, "region");
                if (regionKey == null || regionKey.isBlank()) {
                    warnings.add("Dimension '" + dimensionKey + "' has a blank region entry at index " + i + ".");
                    continue;
                }
                File regionFile = new File(regionsFolder, regionKey + ".json");
                if (!regionFile.isFile()) {
                    blockingErrors.add("Dimension '" + dimensionKey + "' references missing region '" + regionKey + "'.");
                    continue;
                }

                JSONObject regionJson;
                try {
                    regionJson = PackValidationIo.parseJson(regionFile);
                } catch (Throwable e) {
                    blockingErrors.add("Region '" + regionKey + "' has invalid JSON: " + e.getMessage());
                    continue;
                }

                validateRegionLand(regionKey, regionJson, blockingErrors);
                if (regionJson.has("land")) {
                    regionsWithLand.putIfAbsent(dimensionKey, regionKey);
                }
                // Sea, shore and cave lists may be empty; land is what every other list falls back to.
                int landBiomes = countBiomeRefs(regionJson, "landBiomes", biomesFolder, regionKey, warnings);
                countBiomeRefs(regionJson, "seaBiomes", biomesFolder, regionKey, warnings);
                countBiomeRefs(regionJson, "shoreBiomes", biomesFolder, regionKey, warnings);
                countBiomeRefs(regionJson, "caveBiomes", biomesFolder, regionKey, warnings);
                if (landBiomes == 0 && !regionJson.has("land")) {
                    blockingErrors.add("Region '" + regionKey + "' has no landBiomes; every region needs at least one land biome.");
                }
                resolvedRegions++;
            }

            if (resolvedRegions == 0) {
                blockingErrors.add("Dimension '" + dimensionKey + "' has no resolvable regions.");
            }
        }
        dimensions.forEach((key, dimension) -> validateLandDimension(key, dimension, regionsWithLand, blockingErrors));
    }

    /** Land of another dimension fills whole columns, so its dimension cannot be changed as a whole or stacked. */
    private static void validateLandDimension(String dimensionKey, JSONObject dimension, Map<String, String> regionsWithLand,
                                              List<String> errors) {
        String context = "Dimension '" + dimensionKey + "'";
        String upper = dimension.optString("upperDimension", "none");
        boolean hasUpper = upper != null && !upper.isEmpty() && !upper.equalsIgnoreCase("none");
        String region = regionsWithLand.get(dimensionKey);
        if (region != null) {
            for (String field : REFUSED_BESIDE_LAND) {
                if (field.equals("upperDimension") ? hasUpper : dimension.has(field) && !dimension.isNull(field)) {
                    errors.add(context + " cannot use " + field + ", because its region '" + region + "' takes its land from another dimension.");
                }
            }
        }
        if (hasUpper) {
            validateLandLayer(context + " upperDimension", upper, regionsWithLand, errors);
        }
        JSONObject stack = dimension.optJSONObject("dimensionStack");
        JSONArray layers = stack == null ? null : stack.optJSONArray("dimensions");
        for (int layer = 0; layers != null && layer < layers.length(); layer++) {
            if (!dimensionKey.equals(layers.opt(layer))) {
                validateLandLayer(context + " dimensionStack", layers.optString(layer, ""), regionsWithLand, errors);
            }
        }
    }

    private static void validateLandLayer(String context, String layer, Map<String, String> regionsWithLand, List<String> errors) {
        String region = regionsWithLand.get(layer);
        if (region != null) {
            errors.add(context + " cannot use '" + layer + "', because its region '" + region + "' takes its land from another dimension.");
        }
    }

    private static void validateRegionLand(String regionKey, JSONObject region, List<String> errors) {
        if (!region.has("land")) {
            return;
        }
        String context = "Region '" + regionKey + "' land";
        JSONObject land = region.optJSONObject("land");
        if (land == null) {
            errors.add(context + " must be an object.");
            return;
        }
        String dimension = land.optString("dimension", "");
        if (!RESOURCE_KEY.matcher(dimension).matches()) {
            errors.add(context + ".dimension must be a dimension key such as minecraft:overworld, but was '" + dimension + "'.");
            return;
        }
        validateFiniteNumber(land, "bend", PackLimits.MIN_LAND_BEND, PackLimits.MAX_LAND_BEND, context, errors);
        validateInteger(land, "border", PackLimits.MIN_LAND_BORDER, PackLimits.MAX_LAND_BORDER, context, errors);
        for (String field : REPLACED_BY_LAND) {
            Object value = region.opt(field);
            boolean empty = value == null || region.isNull(field)
                    || value instanceof JSONArray list && list.length() == 0
                    || value instanceof JSONObject object && object.length() == 0;
            if (!empty) {
                errors.add("Region '" + regionKey + "' takes its land from " + dimension + ", so it cannot set " + field + ".");
            }
        }
    }

    private static void validateUpperDimension(String dimensionKey, JSONObject dimension, Set<String> dimensionKeys,
                                               List<String> errors) {
        if (!dimension.has("upperDimension") || dimension.isNull("upperDimension")) {
            return;
        }
        Object value = dimension.opt("upperDimension");
        if (!(value instanceof String key)) {
            errors.add("Dimension '" + dimensionKey + "' upperDimension must be a dimension key.");
            return;
        }
        if (!key.isEmpty() && !key.equalsIgnoreCase("none") && !dimensionKeys.contains(key)) {
            errors.add("Dimension '" + dimensionKey + "' upperDimension references missing dimension '" + key + "'.");
        }
    }

    static void validateBorrowedDimensionType(String dimensionKey, JSONObject dimension, boolean borrowingSupported,
                                              List<String> errors) {
        if (!dimension.has(BORROWED_DIMENSION_TYPE) || dimension.isNull(BORROWED_DIMENSION_TYPE)) {
            return;
        }
        Object value = dimension.opt(BORROWED_DIMENSION_TYPE);
        if (value instanceof String key && key.isEmpty()) {
            return;
        }
        if (!(value instanceof String key) || !RESOURCE_KEY.matcher(key).matches()) {
            errors.add("Dimension '" + dimensionKey + "' " + BORROWED_DIMENSION_TYPE
                    + " must be a namespaced dimension type key such as aether:the_aether, but was '" + value + "'.");
            return;
        }
        if (!borrowingSupported) {
            errors.add("Dimension '" + dimensionKey + "' sets " + BORROWED_DIMENSION_TYPE + " to '" + key
                    + "', which only Fabric, Forge, and NeoForge servers support. This server generates its own Iris dimension type, so remove "
                    + BORROWED_DIMENSION_TYPE + " to use this pack here.");
        }
    }

    private static boolean borrowedDimensionTypesSupported() {
        return !IrisPlatforms.isBound() || IrisPlatforms.get().supportsBorrowedDimensionTypes();
    }

    static void validateObjectScaleFactor(String dimensionKey, JSONObject dimension, List<String> errors) {
        validateFiniteNumber(dimension, "allObjectScaleFactor", IrisObjectScale.MINIMUM_FACTOR,
                IrisObjectScale.MAXIMUM_FACTOR, "Dimension '" + dimensionKey + "'", errors);
    }

    private static void validateSamplingStep(String dimensionKey, JSONObject dimension, String field, int minimum, List<String> errors) {
        if (!dimension.has(field)) {
            return;
        }
        Object value = dimension.opt(field);
        if (value instanceof Number number) {
            double step = number.doubleValue();
            if (step == minimum || step == minimum * 2D || step == minimum * 4D || step == minimum * 8D) {
                return;
            }
        }
        errors.add("Dimension '" + dimensionKey + "' " + field + " must be one of " + minimum + ", "
                + minimum * 2 + ", " + minimum * 4 + ", or " + minimum * 8 + ".");
    }

    static void validateDimensionStack(File packFolder, String dimensionKey, JSONObject dimension, Set<String> dimensionKeys,
                                       List<String> blockingErrors) {
        if (!dimension.has("dimensionStack")) {
            return;
        }
        String context = "Dimension '" + dimensionKey + "' dimensionStack";
        JSONObject stack = dimension.optJSONObject("dimensionStack");
        if (stack == null) {
            blockingErrors.add(context + " must be an object.");
            return;
        }

        String upperDimension = dimension.optString("upperDimension", "none");
        if (upperDimension != null && !upperDimension.isEmpty()
                && !upperDimension.equalsIgnoreCase("none")) {
            blockingErrors.add(context + " cannot be used with upperDimension.");
        }

        JSONArray dimensions = stack.optJSONArray("dimensions");
        if (dimensions == null) {
            blockingErrors.add(context + ".dimensions must be an array.");
        } else {
            int hostOccurrences = 0;
            if (dimensions.length() < PackLimits.MIN_STACK_DIMENSIONS) {
                blockingErrors.add(context + ".dimensions must contain at least two dimension keys.");
            }
            for (int index = 0; index < dimensions.length(); index++) {
                Object rawKey = dimensions.opt(index);
                if (!(rawKey instanceof String key) || key.isBlank()) {
                    blockingErrors.add(context + ".dimensions[" + index + "] must be a nonblank dimension key.");
                    continue;
                }
                if (!dimensionKeys.contains(key)) {
                    blockingErrors.add(context + ".dimensions[" + index + "] references missing dimension '"
                            + key + "'.");
                }
                if (dimensionKey.equals(key)) {
                    hostOccurrences++;
                }
            }
            if (hostOccurrences != 1) {
                blockingErrors.add(context + ".dimensions must contain its host dimension key '"
                        + dimensionKey + "' exactly once.");
            }
            if (dimensions.length() > 0) {
                Object rawLast = dimensions.opt(dimensions.length() - 1);
                if (rawLast instanceof String lastKey && !dimensionKey.equals(lastKey)) {
                    blockingErrors.add(context + ".dimensions must end with its host dimension key '"
                            + dimensionKey + "'.");
                }
            }
        }

        validateInteger(stack, "spacer", PackLimits.MIN_STACK_SPACER, PackLimits.MAX_STACK_SPACER, context, blockingErrors);
        validateDimensionStackBlend(packFolder, context, stack, blockingErrors);
    }

    private static void validateDimensionStackBlend(File packFolder, String context, JSONObject stack,
                                                    List<String> blockingErrors) {
        if (!stack.has("blend")) {
            return;
        }
        JSONObject blend = stack.optJSONObject("blend");
        if (blend == null) {
            blockingErrors.add(context + ".blend must be an object.");
            return;
        }
        if (blend.has("amplitude")) {
            validateInteger(blend, "amplitude", PackLimits.MIN_STACK_BLEND_AMPLITUDE, PackLimits.MAX_STACK_BLEND_AMPLITUDE, context + ".blend", blockingErrors);
        }
        if (blend.has("style")) {
            Object rawStyle = blend.opt("style");
            boolean styleObject = rawStyle instanceof JSONObject;
            boolean styleSnippet = rawStyle instanceof String reference
                    && new SnippetFolder(STYLE_SNIPPET_TYPE).holds(reference);
            if (!styleObject && !styleSnippet) {
                blockingErrors.add(context + ".blend.style must be an object or style snippet reference.");
                return;
            }
            if (styleSnippet) {
                validateDimensionStackStyleSnippet(
                        packFolder, context + ".blend.style", (String) rawStyle, blockingErrors);
            }
        }
    }

    private static void validateDimensionStackStyleSnippet(File packFolder, String context, String reference,
                                                           List<String> blockingErrors) {
        try {
            SnippetFolder.Lookup snippet = new SnippetFolder(STYLE_SNIPPET_TYPE).find(packFolder, reference);
            if (!snippet.found()) {
                blockingErrors.add(context + " references missing style snippet '" + reference + "'.");
                return;
            }
            PackValidationIo.parseJson(snippet.file());
        } catch (Throwable error) {
            blockingErrors.add(context + " references invalid style snippet '" + reference + "': "
                    + error.getMessage());
        }
    }

    private static boolean includesOreStep(JSONArray steps) {
        if (steps == null) return false;
        for (Object step : steps) {
            if ("UNDERGROUND_ORES".equalsIgnoreCase(String.valueOf(step).trim())) return true;
        }
        return false;
    }

    private static boolean deniesVanillaOres(JSONArray disabled) {
        if (disabled == null) return false;
        for (Object entry : disabled) {
            if (Set.of("minecraft:ore", "minecraft:").contains(String.valueOf(entry).trim().toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    static void validateImportedFeatureHeight(File packFolder, String dimensionKey, JSONObject dimension,
                                              List<String> warnings) {
        JSONObject importedFeatures = dimension.optJSONObject("importedFeatures");
        if (importedFeatures == null || !importedFeatures.optBoolean("enabled", false)) {
            return;
        }
        JSONArray allowed = importedFeatures.optJSONArray("steps");
        if ((allowed != null && allowed.length() > 0 && !includesOreStep(allowed))
                || includesOreStep(importedFeatures.optJSONArray("disabledSteps"))
                || deniesVanillaOres(importedFeatures.optJSONArray("disabled"))) {
            return;
        }
        JSONObject height = resolveDimensionHeight(packFolder, dimension);
        int minY = height == null ? PackLimits.DEFAULT_MIN_Y : (int) height.optDouble("min", PackLimits.DEFAULT_RANGE_MIN);
        int maxY = height == null ? PackLimits.DEFAULT_MAX_Y : (int) height.optDouble("max", PackLimits.DEFAULT_RANGE_MAX);
        // Vanilla anchors ore bands to the world bottom and top, so any height other than -64..320 moves them.
        if (minY == VANILLA_OVERWORLD_MIN_Y && maxY == VANILLA_OVERWORLD_MAX_Y) {
            return;
        }
        warnings.add("Dimension '" + dimensionKey + "' generates the ores of Minecraft in a " + minY + ".." + maxY
                + " world. They shift with the height; remove them with importedFeatures.disabled"
                + " (minecraft:ore) or disabledSteps (UNDERGROUND_ORES).");
    }

    static void validateStaticObjects(File packFolder, String dimensionKey, JSONObject dimension,
                                      List<String> blockingErrors) {
        if (!dimension.has("staticObjects") && !dimension.has("dragonCrystals") && !dimension.has("dragonGateways")) {
            return;
        }
        JSONObject height = resolveDimensionHeight(packFolder, dimension);
        int minY = height == null ? PackLimits.DEFAULT_MIN_Y : (int) height.optDouble("min", PackLimits.DEFAULT_RANGE_MIN);
        int maxY = height == null ? PackLimits.DEFAULT_MAX_Y : (int) height.optDouble("max", PackLimits.DEFAULT_RANGE_MAX);
        PackStaticObjectValidator.validate(packFolder, dimensionKey, dimension, minY, maxY, blockingErrors);
        PackStaticObjectValidator.validateDragonCrystals(packFolder, dimensionKey, dimension, minY, maxY, blockingErrors);
        PackStaticObjectValidator.validateDragonGateways(packFolder, dimensionKey, dimension, minY, maxY, blockingErrors);
    }

    static void validateImportedStructurePolicy(String dimensionKey, JSONObject dimension,
                                                List<String> blockingErrors) {
        if (!dimension.has("importedStructures")) {
            return;
        }
        if (dimension.isNull("importedStructures")) {
            blockingErrors.add("Dimension '" + dimensionKey + "' importedStructures must be an object.");
            return;
        }
        JSONObject policy = dimension.optJSONObject("importedStructures");
        if (policy == null) {
            blockingErrors.add("Dimension '" + dimensionKey + "' importedStructures must be an object.");
            return;
        }
        validateStructureKeyList(dimensionKey, policy, "disabled", blockingErrors);
        validateStructureKeyList(dimensionKey, policy, "disabledExact", blockingErrors);
        validateFrequencyOverrides(dimensionKey, policy, blockingErrors);
        JSONArray adjustments = policy.optJSONArray("adjustments");
        if (adjustments == null) {
            if (policy.has("adjustments")) {
                blockingErrors.add("Dimension '" + dimensionKey
                        + "' importedStructures.adjustments must be an array.");
            }
            return;
        }
        for (int index = 0; index < adjustments.length(); index++) {
            JSONObject adjustment = adjustments.optJSONObject(index);
            if (adjustment == null) {
                blockingErrors.add("Dimension '" + dimensionKey
                        + "' importedStructures.adjustments has a non-object entry at index " + index + ".");
                continue;
            }
            validateStructureKeyList(dimensionKey, adjustment, "match", blockingErrors);
            validateAdjustmentYBand(dimensionKey, adjustment, index, blockingErrors);
            PackStructurePlacementValidator.validateNativeTerrain("Dimension '" + dimensionKey
                    + "' importedStructures.adjustments[" + index + "]", adjustment, blockingErrors);
        }
    }

    private static void validateFrequencyOverrides(String dimensionKey, JSONObject policy,
                                                   List<String> blockingErrors) {
        if (!policy.has("frequencyOverrides")) {
            return;
        }
        JSONArray overrides = policy.optJSONArray("frequencyOverrides");
        if (overrides == null) {
            blockingErrors.add("Dimension '" + dimensionKey
                    + "' importedStructures.frequencyOverrides must be an array.");
            return;
        }
        for (int index = 0; index < overrides.length(); index++) {
            JSONObject override = overrides.optJSONObject(index);
            String path = "Dimension '" + dimensionKey
                    + "' importedStructures.frequencyOverrides[" + index + "]";
            if (override == null) {
                blockingErrors.add(path + " must be an object.");
                continue;
            }
            Object rawKey = override.opt("structureSet");
            if (!(rawKey instanceof String key)
                    || key.isBlank()
                    || !PackValidator.RESOURCE_KEY_PATTERN.matcher(key.trim()).matches()) {
                blockingErrors.add(path + ".structureSet must be a namespaced registry key.");
            }
            PackJsonFieldChecks.validateOptionalDoubleRange(
                    path, override, "multiplier",
                    PackLimits.MIN_STRUCTURE_FREQUENCY, PackLimits.MAX_STRUCTURE_FREQUENCY, blockingErrors);
        }
    }

    private static void validateAdjustmentYBand(String dimensionKey, JSONObject adjustment, int index,
                                                List<String> blockingErrors) {
        if (!adjustment.has("yBand") || adjustment.opt("yBand") == JSONObject.NULL) {
            return;
        }
        String path = "Dimension '" + dimensionKey
                + "' importedStructures.adjustments[" + index + "].yBand";
        JSONObject band = adjustment.optJSONObject("yBand");
        if (band == null) {
            blockingErrors.add(path + " must be an object.");
            return;
        }
        PackJsonFieldChecks.validateOptionalIntegerRange(path, band, "min",
                -PackLimits.MAX_STRUCTURE_Y_BAND, PackLimits.MAX_STRUCTURE_Y_BAND, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, band, "max",
                -PackLimits.MAX_STRUCTURE_Y_BAND, PackLimits.MAX_STRUCTURE_Y_BAND, blockingErrors);
    }

    private static void validateStructureKeyList(String dimensionKey, JSONObject owner, String field,
                                                 List<String> blockingErrors) {
        if (!owner.has(field)) {
            return;
        }
        JSONArray keys = owner.optJSONArray(field);
        if (keys == null) {
            blockingErrors.add("Dimension '" + dimensionKey + "' structure policy field '"
                    + field + "' must be an array.");
            return;
        }
        for (int index = 0; index < keys.length(); index++) {
            Object value = keys.opt(index);
            if (!(value instanceof String key) || key.isBlank()) {
                blockingErrors.add("Dimension '" + dimensionKey + "' structure policy field '"
                        + field + "' has a blank or non-string entry at index " + index + ".");
            }
        }
    }

    private static int countBiomeRefs(JSONObject regionJson, String field, File biomesFolder, String regionKey, List<String> warnings) {
        JSONArray arr = regionJson.optJSONArray(field);
        if (arr == null) {
            return 0;
        }
        int resolved = 0;
        for (int i = 0; i < arr.length(); i++) {
            String biomeKey = PackValidationIo.referenceKey(arr, i, "biome");
            if (biomeKey == null || biomeKey.isBlank()) {
                continue;
            }
            File biomeFile = new File(biomesFolder, biomeKey + ".json");
            if (!biomeFile.isFile()) {
                warnings.add("Region '" + regionKey + "' references missing biome '" + biomeKey + "' in " + field + ".");
                continue;
            }
            resolved++;
        }
        return resolved;
    }

    /**
     * Mirrors the IrisDimensionType constructor checks so a pack that would throw at world creation
     * fails validation instead. Defaults must match the POJOs exactly: dimensionHeight absent means
     * the IrisDimension field initializer (-64..320); present-but-partial means the IrisRange field
     * initializers (min 16, max 32); logicalHeight absent means 256.
     */
    static void validateDimensionHeights(File packFolder, String dimensionKey, JSONObject dimJson, List<String> blockingErrors) {
        if (dimJson.has("dimensionHeight") && dimJson.isNull("dimensionHeight")) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight must be an object or a range snippet reference.");
            return;
        }
        JSONObject range = resolveDimensionHeight(packFolder, dimJson);
        if (range == null && dimJson.has("dimensionHeight")) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight must be an object or a resolvable range snippet reference.");
            return;
        }
        if (range != null) {
            boolean validMin = validateHeightNumber(range, "min", dimensionKey, blockingErrors);
            boolean validMax = validateHeightNumber(range, "max", dimensionKey, blockingErrors);
            if (!validMin || !validMax) {
                return;
            }
        }

        if (dimJson.has("logicalHeight") && !dimJson.isNull("logicalHeight")) {
            double logicalHeightValue = dimJson.optDouble("logicalHeight", Double.NaN);
            if (!Double.isFinite(logicalHeightValue) || logicalHeightValue != Math.rint(logicalHeightValue)
                    || logicalHeightValue < Integer.MIN_VALUE || logicalHeightValue > Integer.MAX_VALUE) {
                blockingErrors.add("Dimension '" + dimensionKey + "' logicalHeight must be an integer.");
                return;
            }
        }
        int minY;
        int maxY;
        if (range == null) {
            minY = PackLimits.DEFAULT_MIN_Y;
            maxY = PackLimits.DEFAULT_MAX_Y;
        } else {
            minY = (int) numberOr(range, "min", PackLimits.DEFAULT_RANGE_MIN);
            maxY = (int) numberOr(range, "max", PackLimits.DEFAULT_RANGE_MAX);
        }
        int height = maxY - minY;
        int logicalHeight = (int) numberOr(dimJson, "logicalHeight", PackLimits.DEFAULT_LOGICAL_HEIGHT);

        if (height < IrisDimensionType.MIN_HEIGHT || height > IrisDimensionType.MAX_HEIGHT) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight span (max - min) is " + height
                    + "; it must be between " + IrisDimensionType.MIN_HEIGHT + " and " + IrisDimensionType.MAX_HEIGHT + ".");
        } else if ((height & (IrisDimensionType.HEIGHT_STEP - 1)) != 0) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight span (max - min) is " + height
                    + "; it must be a multiple of " + IrisDimensionType.HEIGHT_STEP + ".");
        }
        if (minY < IrisDimensionType.MIN_MIN_Y || minY > IrisDimensionType.MAX_MIN_Y) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight.min is " + minY
                    + "; it must be between " + IrisDimensionType.MIN_MIN_Y + " and " + IrisDimensionType.MAX_MIN_Y + ".");
        } else if ((minY & (IrisDimensionType.HEIGHT_STEP - 1)) != 0) {
            blockingErrors.add("Dimension '" + dimensionKey + "' dimensionHeight.min is " + minY
                    + "; it must be a multiple of " + IrisDimensionType.HEIGHT_STEP + ".");
        }
        if (logicalHeight < IrisDimensionType.MIN_LOGICAL_HEIGHT) {
            blockingErrors.add("Dimension '" + dimensionKey + "' logicalHeight is " + logicalHeight + "; it cannot be negative.");
        } else if (logicalHeight > height) {
            blockingErrors.add("Dimension '" + dimensionKey + "' logicalHeight is " + logicalHeight
                    + "; it cannot be greater than the dimension height of " + height + ".");
        }
    }

    // JSONObject.optDouble prints a stack trace for a key that is left out.
    static double numberOr(JSONObject object, String key, double fallback) {
        return object.isNull(key) ? fallback : object.optDouble(key, fallback);
    }

    static void validateWorldBoundary(String dimensionKey, JSONObject dimension, List<String> blockingErrors) {
        if (!dimension.has("worldBoundary")) {
            return;
        }
        if (dimension.isNull("worldBoundary")) {
            blockingErrors.add("Dimension '" + dimensionKey + "' worldBoundary must be an object.");
            return;
        }
        JSONObject boundary = dimension.optJSONObject("worldBoundary");
        if (boundary == null) {
            blockingErrors.add("Dimension '" + dimensionKey + "' worldBoundary must be an object.");
            return;
        }

        String context = "Dimension '" + dimensionKey + "' worldBoundary";
        validateFiniteNumber(boundary, "size", PackLimits.MIN_WORLD_BOUNDARY_SIZE, IrisWorldBoundary.MAXIMUM_SIZE, context, blockingErrors);
        validateInteger(boundary, "warningDistance", IrisWorldBoundary.MINIMUM_WARNING_DISTANCE, Integer.MAX_VALUE, context, blockingErrors);
        validateFiniteNumber(boundary, "damageBuffer", IrisWorldBoundary.MINIMUM_DAMAGE_BUFFER, Double.MAX_VALUE, context, blockingErrors);
        validateFiniteNumber(boundary, "damageAmount", IrisWorldBoundary.MINIMUM_DAMAGE_AMOUNT, Double.MAX_VALUE, context, blockingErrors);

        if (!boundary.has("center")) {
            return;
        }
        if (boundary.isNull("center")) {
            blockingErrors.add(context + ".center must be an object.");
            return;
        }
        JSONObject center = boundary.optJSONObject("center");
        if (center == null) {
            blockingErrors.add(context + ".center must be an object.");
            return;
        }
        validateFiniteNumber(center, "x", -IrisWorldBoundary.MAXIMUM_CENTER,
                IrisWorldBoundary.MAXIMUM_CENTER, context + ".center", blockingErrors);
        validateFiniteNumber(center, "z", -IrisWorldBoundary.MAXIMUM_CENTER,
                IrisWorldBoundary.MAXIMUM_CENTER, context + ".center", blockingErrors);
    }

    private static void validateFiniteNumber(JSONObject owner, String field, double minimum, double maximum,
                                             String context, List<String> blockingErrors) {
        if (!owner.has(field)) {
            return;
        }
        Object raw = owner.opt(field);
        if (!(raw instanceof Number number)) {
            blockingErrors.add(context + "." + field + " must be a number.");
            return;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            blockingErrors.add(context + "." + field + " must be finite and between "
                    + decimalLabel(minimum) + " and " + decimalLabel(maximum) + ".");
        }
    }

    private static void validateInteger(JSONObject owner, String field, int minimum, int maximum,
                                        String context, List<String> blockingErrors) {
        if (!owner.has(field)) {
            return;
        }
        Object raw = owner.opt(field);
        if (!(raw instanceof Number number)) {
            blockingErrors.add(context + "." + field + " must be an integer.");
            return;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value) || value < minimum || value > maximum) {
            blockingErrors.add(context + "." + field + " must be an integer between "
                    + minimum + " and " + maximum + ".");
        }
    }

    private static String decimalLabel(double value) {
        if (Math.abs(value) <= Long.MAX_VALUE && value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    private static boolean validateHeightNumber(JSONObject range, String field, String dimensionKey, List<String> errors) {
        if (!range.has(field) || range.isNull(field)) {
            return true;
        }
        Object value = range.opt(field);
        double number;
        try {
            if (value instanceof Number numeric) {
                number = numeric.doubleValue();
            } else if (value instanceof String text) {
                number = Double.parseDouble(text);
            } else {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            errors.add("Dimension '" + dimensionKey + "' dimensionHeight." + field + " must be a finite number.");
            return false;
        }
        if (!Double.isFinite(number)) {
            errors.add("Dimension '" + dimensionKey + "' dimensionHeight." + field + " must be a finite number.");
            return false;
        }
        return true;
    }

    private static JSONObject resolveDimensionHeight(File packFolder, JSONObject dimJson) {
        if (!dimJson.has("dimensionHeight") || dimJson.isNull("dimensionHeight")) {
            return null;
        }

        JSONObject inline = dimJson.optJSONObject("dimensionHeight");
        if (inline != null) {
            return inline;
        }

        String reference = dimJson.optString("dimensionHeight", null);
        if (reference == null || !reference.startsWith("snippet/")) {
            return null;
        }
        SnippetFolder.Lookup snippet = new SnippetFolder(RANGE_SNIPPET_TYPE).find(packFolder, reference);
        if (!snippet.found()) {
            return null;
        }
        try {
            return PackValidationIo.parseJson(snippet.file());
        } catch (Throwable e) {
            return null;
        }
    }
}
