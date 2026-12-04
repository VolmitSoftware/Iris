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

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.JigsawSourceMetadata;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Checks the native structure sources of a placement against the live registries: registered and unique keys,
 * weights, jigsaw assembly overrides, and that each jigsaw stays within Minecraft's structure reference range.
 */
final class NativeStructureSourceRules {
    private static final long MAX_REFERENCE_RANGE_BLOCKS = 128L;

    private final StructureRegistrySnapshot registries;
    private final List<String> blockingErrors;

    NativeStructureSourceRules(StructureRegistrySnapshot registries, List<String> blockingErrors) {
        this.registries = registries;
        this.blockingErrors = blockingErrors;
    }

    void validateSources(String placementPath, JSONArray nativeStructures) {
        Set<String> sourceKeys = new HashSet<>();
        long totalWeight = 0L;
        for (int sourceIndex = 0; sourceIndex < nativeStructures.length(); sourceIndex++) {
            String sourcePath = placementPath + ".nativeStructures[" + sourceIndex + "]";
            JSONObject source = nativeStructures.optJSONObject(sourceIndex);
            if (source == null) {
                blockingErrors.add(sourcePath + " must be an object.");
                continue;
            }
            String structureKey = source.optString("structure", "").trim();
            validateSourceKey(sourcePath, structureKey, sourceKeys);
            Integer weight = PackLootValidator.lootInteger(source, "weight", 1, sourcePath, blockingErrors);
            PackLootValidator.requireMinimum(sourcePath + ".weight", weight, 1, blockingErrors);
            if (weight != null && weight > 0) {
                totalWeight += weight;
            }
            validateJigsawSource(sourcePath, structureKey.toLowerCase(Locale.ROOT), source);
        }
        if (totalWeight > Integer.MAX_VALUE) {
            blockingErrors.add(placementPath + ".nativeStructures total weight exceeds "
                    + Integer.MAX_VALUE + ".");
        }
    }

    /** Checks the reference range of a registered jigsaw a terrain adjustment applies to. */
    void validateRegisteredJigsawEnvelope(String sourcePath, String structureKey) {
        JigsawSourceMetadata metadata = resolveJigsawMetadata(sourcePath, structureKey);
        if (metadata != null) {
            validateReferenceEnvelope(sourcePath, structureKey, null, metadata);
        }
    }

    private void validateSourceKey(String sourcePath, String structureKey, Set<String> sourceKeys) {
        Set<String> registeredStructures = registries.structures();
        if (!PackValidator.RESOURCE_KEY_PATTERN.matcher(structureKey).matches()) {
            blockingErrors.add(sourcePath + ".structure must be a namespaced registry key.");
        } else if (!registeredStructures.isEmpty()
                && !registeredStructures.contains(structureKey.toLowerCase(Locale.ROOT))) {
            blockingErrors.add(sourcePath + ".structure '" + structureKey
                    + "' is not a registered structure.");
        }
        if (!structureKey.isEmpty() && !sourceKeys.add(structureKey.toLowerCase(Locale.ROOT))) {
            blockingErrors.add(sourcePath + ".structure duplicates native source '" + structureKey + "'.");
        }
    }

    private void validateJigsawSource(String sourcePath, String normalizedStructureKey, JSONObject source) {
        boolean registeredJigsaw = registries.jigsaws().contains(normalizedStructureKey);
        JSONObject jigsaw = source.optJSONObject("jigsaw");
        if (source.has("jigsaw") && source.opt("jigsaw") != JSONObject.NULL && jigsaw == null) {
            blockingErrors.add(sourcePath + ".jigsaw must be an object.");
        } else if (jigsaw != null) {
            if (!registries.jigsaws().isEmpty() && !registeredJigsaw) {
                blockingErrors.add(sourcePath
                        + ".jigsaw requires a registered jigsaw structure.");
            }
            validateJigsawAssembly(sourcePath + ".jigsaw", jigsaw);
        }
        JigsawSourceMetadata sourceMetadata = registeredJigsaw
                ? resolveJigsawMetadata(sourcePath, normalizedStructureKey)
                : null;
        if (registeredJigsaw && sourceMetadata == null) {
            return;
        }
        if (registeredJigsaw || jigsaw != null) {
            validateReferenceEnvelope(sourcePath, normalizedStructureKey, jigsaw, sourceMetadata);
        }
    }

    private void validateReferenceEnvelope(String sourcePath, String structureKey,
                                           JSONObject jigsaw, JigsawSourceMetadata sourceMetadata) {
        boolean overriddenDistance = jigsaw != null && jigsaw.has("maxDistanceHorizontal");
        Integer maximumDistance = overriddenDistance
                ? StructurePlacementSettingsRules.integerValue(jigsaw, "maxDistanceHorizontal", -1)
                : sourceMetadata == null ? null : sourceMetadata.maxDistanceHorizontal();
        if (maximumDistance == null || maximumDistance < 0) {
            return;
        }
        Integer startElementSpan = effectiveStartElementSpan(sourcePath, structureKey, jigsaw, sourceMetadata);
        if (startElementSpan == null) {
            return;
        }
        long assemblySpan = Math.max(maximumDistance, startElementSpan);
        if (assemblySpan > MAX_REFERENCE_RANGE_BLOCKS) {
            String distancePath = overriddenDistance
                    ? ".jigsaw.maxDistanceHorizontal" : " registered jigsaw source max-distance";
            blockingErrors.add(sourcePath + distancePath + " and its actual structure content"
                    + " (" + startElementSpan + "-block maximum start element and "
                    + maximumDistance + "-block maximum assembly distance) must not exceed Minecraft's"
                    + " 128-block (8-chunk) structure reference range.");
        }
    }

    /** The span of the start piece, from the overriding start pool when one is set, or null after a failure. */
    private Integer effectiveStartElementSpan(String sourcePath, String structureKey, JSONObject jigsaw,
                                              JigsawSourceMetadata sourceMetadata) {
        int sourceSpan = sourceMetadata == null ? 0 : sourceMetadata.maxStartElementHorizontalSpan();
        if (jigsaw == null || !jigsaw.has("startPool")) {
            return sourceSpan;
        }
        String startPool = jigsaw.optString("startPool", "").trim();
        if (startPool.isEmpty() || registries.hooks() == null) {
            return sourceSpan;
        }
        try {
            int resolvedSpan = registries.hooks().jigsawStartPoolHorizontalSpan(structureKey, startPool);
            if (resolvedSpan < 0) {
                throw new IllegalStateException("negative horizontal span " + resolvedSpan);
            }
            return resolvedSpan;
        } catch (RuntimeException | LinkageError error) {
            IrisLogging.reportError("Could not resolve the effective native jigsaw start-pool span", error);
            blockingErrors.add(sourcePath + ".jigsaw.startPool '" + startPool
                    + "' could not resolve a bounded live horizontal span: "
                    + PackValidationIo.failureMessage(error) + ".");
            return null;
        }
    }

    private JigsawSourceMetadata resolveJigsawMetadata(String sourcePath, String structureKey) {
        JigsawMetadataResolver resolver = registries.jigsawMetadataResolver();
        if (resolver == null) {
            return null;
        }
        JigsawMetadataResolver.Resolution resolution = resolver.resolve(structureKey);
        if (resolution.metadata() != null) {
            return resolution.metadata();
        }
        blockingErrors.add(sourcePath + " could not resolve live metadata for registered jigsaw source '"
                + structureKey + "': " + resolution.failure() + ".");
        return null;
    }

    private void validateJigsawAssembly(String path, JSONObject assembly) {
        Set<String> registeredPools = registries.pools();
        PackJsonFieldChecks.validateOptionalResourceKey(path, assembly, "startPool", false, blockingErrors);
        String startPool = assembly.optString("startPool", "").trim();
        if (!startPool.isEmpty() && !registeredPools.isEmpty()
                && !registeredPools.contains(startPool.toLowerCase(Locale.ROOT))) {
            blockingErrors.add(path + ".startPool '" + startPool
                    + "' is not a registered template pool.");
        }
        PackJsonFieldChecks.validateOptionalResourceKey(path, assembly, "startJigsawName", true, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, assembly, "maxDepth", 0, 20, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, assembly, "maxDistanceHorizontal", 1, 128, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(path, assembly, "maxDistanceVertical", 1, 4064, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, assembly, "dimensionPaddingBottom", 0, Integer.MAX_VALUE, blockingErrors);
        PackJsonFieldChecks.validateOptionalIntegerRange(
                path, assembly, "dimensionPaddingTop", 0, Integer.MAX_VALUE, blockingErrors);
        if (assembly.has("useExpansionHack")
                && !(assembly.opt("useExpansionHack") instanceof Boolean)) {
            blockingErrors.add(path + ".useExpansionHack must be a boolean.");
        }
        PackJsonFieldChecks.validateOptionalEnum(path, assembly, "projectStartToHeightmap",
                Set.of("SOURCE", "NONE", "WORLD_SURFACE_WG", "WORLD_SURFACE",
                        "OCEAN_FLOOR_WG", "OCEAN_FLOOR", "MOTION_BLOCKING",
                        "MOTION_BLOCKING_NO_LEAVES"), blockingErrors);
        PackJsonFieldChecks.validateOptionalEnum(path, assembly, "liquidSettings",
                Set.of("SOURCE", "IGNORE_WATERLOGGING", "APPLY_WATERLOGGING"), blockingErrors);
    }
}
