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

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.image.IrisImage;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class PackValidator {
    static final String CACHE_FOLDER = "cache";
    static final String OBJECTS_FOLDER = "objects";
    static final String LOOT_FOLDER = "loot";
    static final String DIMENSIONS_FOLDER = "dimensions";
    static final String STRUCTURES_FOLDER = "structures";
    static final List<String> STRUCTURE_HOST_FOLDERS = List.of(DIMENSIONS_FOLDER, "regions", "biomes");
    static final List<String> UNSUPPORTED_STRUCTURE_TRANSFORM_FIELDS = List.of("rotation", "translate", "scale");
    static final Pattern RESOURCE_KEY_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final int BLOCKING_REASON_LIMIT = 3;
    private static final int MISSING_CONTENT_SUBJECTS_PER_KEY = 3;
    private static final String MISSING_CONTENT_KEY_SEPARATOR = " | ";
    private static final Set<CompatAction> REMOVING_ACTIONS = EnumSet.of(CompatAction.EXCLUDED, CompatAction.DROPPED);
    /**
     * Binary assets, not key-bearing registrants: an object is gated through the placements that can place it
     * (palette header only) and images carry no registry keys, so loading every one of them here would parse the
     * whole object library for nothing.
     */
    private static final Set<Class<?>> UNGATED_LOADERS =
            Set.of(IrisObject.class, IrisImage.class);

    private PackValidator() {
    }

    public static PackValidationResult validate(File packFolder) {
        return validate(packFolder, true, null, () -> false);
    }

    /**
     * Gates content through {@code loadedPack} instead of a detached loader, so a caller that goes on to build a
     * runtime from the same data does not load the pack a second time. The data stays open.
     */
    public static PackValidationResult validateStudio(File packFolder, IrisData loadedPack) {
        return validate(packFolder, true, Objects.requireNonNull(loadedPack, "loadedPack"), () -> false);
    }

    /**
     * Adds what the author of a loadable pack may want to look at. This bakes every recipe, so only a check someone
     * asked for includes it, and it is neither published nor cached.
     */
    public static PackValidationResult withAdvice(File packFolder, PackValidationResult result) {
        if (!result.isLoadable()) {
            return result;
        }
        List<String> warnings = new ArrayList<>(result.getWarnings());
        IrisData data = null;
        try {
            data = IrisData.openRuntime(packFolder);
            addDistinct(warnings, LooseBlocks.warnings(data, ProceduralObjectCatalog.KEY_PREFIX));
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Failed to look for loose blocks in pack '" + packFolder.getName() + "'", failure);
        } finally {
            if (data != null) {
                data.close();
            }
        }
        return new PackValidationResult(result.getPackName(), result.getBlockingErrors(), warnings, result.getValidatedAtMillis(),
                result.getCompatFindings(), result.getMinecraftVersion());
    }

    public static PackValidationResult validateForDatapackBootstrap(File packFolder) {
        return validateForPreview(packFolder, () -> false);
    }

    /** Throws a {@link java.util.concurrent.CancellationException} soon after nobody needs the result anymore. */
    public static PackValidationResult validateForPreview(File packFolder, BooleanSupplier stopped) {
        return validate(packFolder, false, null, stopped);
    }

    public static PackValidationResult validateForPackaging(File packFolder) {
        return validate(packFolder, false, null, () -> false);
    }

    public static void requireValidObjectSettings(File packFolder, String dimensionKey, JSONObject dimension) {
        List<String> errors = new ArrayList<>();
        PackDimensionValidator.validateStaticObjects(packFolder, dimensionKey, dimension, errors);
        PackDimensionValidator.validateObjectScaleFactor(dimensionKey, dimension, errors);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", errors));
        }
    }

    private static PackValidationResult validate(File packFolder, boolean validateLiveRegistries,
                                                 IrisData loadedPack, BooleanSupplier stopped) {
        return PackValidationIo.withinValidationRun(stopped, () -> validateWithinRun(packFolder, validateLiveRegistries, loadedPack));
    }

    private static PackValidationResult validateWithinRun(File packFolder, boolean validateLiveRegistries,
                                                          IrisData loadedPack) {
        String packName = packFolder == null ? "<unknown>" : packFolder.getName();
        List<String> blockingErrors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        long validatedAt = System.currentTimeMillis();

        if (packFolder == null || !packFolder.isDirectory()) {
            blockingErrors.add("Pack folder does not exist or is not a directory.");
            return new PackValidationResult(packName, blockingErrors, warnings, validatedAt);
        }

        File dimensionsFolder = new File(packFolder, DIMENSIONS_FOLDER);
        if (!dimensionsFolder.isDirectory()) {
            blockingErrors.add("Missing dimensions/ folder.");
            return new PackValidationResult(packName, blockingErrors, warnings, validatedAt);
        }

        List<File> discoveredDimensions = PackValidationIo.listJsonRecursive(dimensionsFolder);
        if (discoveredDimensions.isEmpty()) {
            blockingErrors.add("No dimension JSON files under dimensions/.");
            return new PackValidationResult(packName, blockingErrors, warnings, validatedAt);
        }
        discoveredDimensions.sort((first, second) -> first.getPath().compareTo(second.getPath()));
        File[] dimensionFiles = discoveredDimensions.toArray(File[]::new);

        // The checks do not depend on each other. Their findings are kept in this order.
        List<Supplier<Runnable>> checks = List.of(
                () -> {
                    List<String> errors = new ArrayList<>();
                    List<String> advice = new ArrayList<>();
                    PackDimensionValidator.validateDimensions(packFolder, dimensionFiles, errors, advice);
                    return () -> {
                        blockingErrors.addAll(errors);
                        warnings.addAll(advice);
                    };
                },
                () -> {
                    List<String> errors = new ArrayList<>();
                    ProceduralObjectValidator.validate(packFolder, errors);
                    return () -> blockingErrors.addAll(errors);
                },
                () -> {
                    PackImageMapValidator.Validation imageMaps = PackImageMapValidator.validate(
                            packFolder, dimensionFiles, validateLiveRegistries);
                    return () -> {
                        addDistinct(blockingErrors, imageMaps.errors());
                        addDistinct(warnings, imageMaps.warnings());
                    };
                },
                () -> {
                    PackHydrologyValidator.Validation hydrology = PackHydrologyValidator.validate(packFolder, dimensionFiles);
                    return () -> {
                        addDistinct(blockingErrors, hydrology.errors());
                        addDistinct(warnings, hydrology.warnings());
                    };
                },
                () -> all(blockingErrors, PackCaveValidator.validate(packFolder)),
                () -> distinct(warnings, PackReachValidator.validate(packFolder)),
                () -> distinct(warnings, PackCustomBiomeValidator.validate(packFolder)),
                () -> distinct(blockingErrors, PackTerrain3DValidator.validate(packFolder)),
                () -> all(blockingErrors, PackNoiseStyleValidator.validate(packFolder)),
                () -> {
                    PackLootValidator.LootGraphIssues loot = PackLootValidator.validateLootGraph(packFolder);
                    return () -> {
                        addDistinct(blockingErrors, loot.errors());
                        addDistinct(warnings, loot.warnings());
                    };
                },
                () -> all(blockingErrors, PackObjectSurfaceValidator.validateObjectSurfaceSupport(packFolder)),
                () -> all(blockingErrors, PackObjectSurfaceValidator.validateUnsupportedStructureTransforms(packFolder)),
                () -> all(blockingErrors, PackObjectSurfaceValidator.validateStructures(packFolder, validateLiveRegistries)),
                () -> all(blockingErrors, PackNativeStructureValidator.validateNativeStructureReplacements(packFolder)),
                () -> all(blockingErrors, PackSpawnValidator.validateSpawnerEntityReferences(
                        new File(packFolder, "spawners"), new File(packFolder, "entities"))),
                () -> all(blockingErrors, PackSpawnValidator.validateCustomBiomeSpawns(
                        new File(packFolder, "biomes"), PackSpawnValidator::resolveEntitySpawnCategory)),
                () -> all(blockingErrors, PackBiomeLayerValidator.validateLayers(new File(packFolder, "biomes"))),
                () -> all(blockingErrors, PackBiomeLayerValidator.validateDecoratorPalettes(
                        new File(packFolder, "biomes"), new File(packFolder, "snippet/decorator"))),
                () -> {
                    PackStyledRangeDefaultValidator.Validation styledRanges = PackStyledRangeDefaultValidator.validate(packFolder);
                    return () -> {
                        addDistinct(blockingErrors, styledRanges.errors());
                        addDistinct(warnings, styledRanges.warnings());
                    };
                });
        PackValidationIo.inParallel(checks, Supplier::get).forEach(Runnable::run);

        // Strict content mode promotes unresolved keys and bad block properties from advisory to blocking. Palette
        // -sourced findings are exempt and stay warnings - see ContentKeyValidator.collectContentKeyIssues.
        ContentKeyValidator.ContentKeyIssues contentKeys = ContentKeyValidator.collectContentKeyIssues(packFolder);

        String minecraftVersion = validateLiveRegistries && IrisPlatforms.isBound()
                ? IrisPlatforms.get().minecraftVersion()
                : null;
        List<CompatFinding> compatFindings = validateLiveRegistries
                ? gateContent(packFolder, dimensionFiles, minecraftVersion, blockingErrors, warnings, loadedPack)
                : List.of();

        // Keys the version gate already names in its own line are not repeated as unknown-key findings.
        Set<String> gatedKeys = compatFindings.stream().map(f -> f.registry().name() + "|" + f.key()).collect(Collectors.toSet());
        boolean strict = ContentKeyValidator.strictContent();
        // A compatibility warning must never erase a strict-mode blocking error.
        addDistinct(strict ? blockingErrors : warnings, contentKeys.strict(strict ? Set.of() : gatedKeys));
        addDistinct(warnings, contentKeys.advisory(gatedKeys));

        return new PackValidationResult(
                packName, blockingErrors, warnings, validatedAt, compatFindings, minecraftVersion);
    }

    /**
     * Forces a complete load of the pack through {@link IrisData} so every registrant and every reachable
     * {@link IrisObjectPlacement} is evaluated by the version-content gate, then folds the resulting findings into
     * this validation. Runs on a detached loader that is closed again, and only on a cache miss (the caller's cache
     * fingerprint already covers the Minecraft version and the registry key sets).
     */
    private static List<CompatFinding> gateContent(
            File packFolder,
            File[] dimensionFiles,
            String minecraftVersion,
            List<String> blockingErrors,
            List<String> warnings,
            IrisData loadedPack
    ) {
        if (!IrisPlatforms.isBound()) {
            return List.of();
        }
        IrisData data = null;
        try {
            data = loadedPack == null ? IrisData.openRuntime(packFolder) : loadedPack;
            if (!data.getContentGate().ready()) {
                return List.of();
            }
            GatedDimensions dimensions = loadEverything(packFolder, data, dimensionFiles, blockingErrors);
            List<CompatFinding> findings = data.getCompatReport().findings();
            applyCompatFindings(minecraftVersion, dimensions.anyExcluded(), findings, blockingErrors, warnings);
            applyRequireAllContent(packFolder.getName(), dimensions.reachedByRequiringDimension(),
                    minecraftVersion, findings, blockingErrors);
            addDistinct(blockingErrors, excludedLandErrors(data, dimensions.regionKeys(), minecraftVersion));
            return findings;
        } catch (Throwable e) {
            IrisLogging.reportError("Version-content gating failed for pack '" + packFolder.getName() + "'", e);
            blockingErrors.add("Version-content gating failed with " + e.getClass().getSimpleName()
                    + ": " + Objects.requireNonNullElse(e.getMessage(), "No failure detail."));
            return List.of();
        } finally {
            if (data != null && data != loadedPack) {
                try {
                    data.close();
                } catch (Throwable closeFailure) {
                    IrisLogging.reportError("Failed to close validation data for pack '" + packFolder.getName() + "'", closeFailure);
                }
            }
        }
    }

    /**
     * Loads every registrant of every loader type (dimensions first, so dimension-level fallbacks are in place before
     * anything else resolves) and evaluates every placement reachable from the dimensions, regions and biomes, plus
     * every static object on each dimension.
     *
     * @return whether any dimension in the pack cannot generate on this server, and what each dimension that opted
     * into requiring all content can reach
     */
    private static GatedDimensions loadEverything(File packFolder, IrisData data, File[] dimensionFiles,
                                                  List<String> blockingErrors) {
        boolean dimensionExcluded = false;
        Map<String, Set<String>> reachedByRequiringDimension = new LinkedHashMap<>();
        Set<String> regionKeys = new LinkedHashSet<>();
        List<String> folders = data.getLoaders().values().stream().map(ResourceLoader::getFolderName).toList();
        File dimensionsFolder = new File(packFolder, DIMENSIONS_FOLDER);
        for (File dimensionFile : dimensionFiles) {
            IrisDimension dimension = data.getDimensionLoader().load(
                    PackValidationIo.deriveKey(dimensionsFolder, dimensionFile), false);
            if (dimension == null) {
                continue;
            }
            if (dimension.isCompatExcluded()) {
                dimensionExcluded = true;
            } else {
                regionKeys.addAll(dimension.getRegionKeys());
                if (dimension.allowsSubterrainFeatures() && dimension.getSubterrainFeatures() != null) {
                    try {
                        SubterrainPlanner.validateFeatures(dimension.getSubterrainFeatures());
                        SubterrainRasterizer.validateMaterials(dimension.getSubterrainFeatures(), data);
                    } catch (IllegalArgumentException | NullPointerException invalid) {
                        blockingErrors.add("Dimension '" + dimension.getLoadKey() + "' subterrainFeatures: "
                                + invalid.getMessage());
                    }
                }
            }
            if (dimension.isRequireAllContent()) {
                reachedByRequiringDimension.put(dimension.getLoadKey(), PackContentReach.referencedFrom(
                        packFolder, dimensionFile, dimension.getLoadKey(), folders));
            }
            // Static objects gate themselves (the walker never descends into them), so ask each one here.
            dimension.evaluateStaticObjectsCompat(data);
        }

        Set<IrisObjectPlacement> placements = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map.Entry<Class<? extends IrisRegistrant>, ResourceLoader<? extends IrisRegistrant>> entry
                : data.getLoaders().entrySet()) {
            if (UNGATED_LOADERS.contains(entry.getKey())) {
                continue;
            }
            for (String key : entry.getValue().getPossibleKeys()) {
                collectPlacements(entry.getValue().load(key, false), placements);
            }
        }
        for (IrisObjectPlacement placement : placements) {
            placement.evaluateCompat(data);
        }
        return new GatedDimensions(dimensionExcluded, reachedByRequiringDimension, regionKeys);
    }

    private record GatedDimensions(boolean anyExcluded, Map<String, Set<String>> reachedByRequiringDimension,
                                   Set<String> regionKeys) {
    }

    /**
     * A region whose land biomes the version-content gate excluded cannot generate. Regions that list no land biome
     * at all are already reported by {@link PackDimensionValidator}.
     */
    private static List<String> excludedLandErrors(IrisData data, Collection<String> regionKeys, String minecraftVersion) {
        List<String> errors = new ArrayList<>();
        for (String regionKey : regionKeys) {
            IrisRegion region = data.getRegionLoader().load(regionKey, false);
            if (region == null || region.isCompatExcluded()) {
                continue;
            }
            List<IrisBiome> land = data.getBiomeLoader().loadAll(region.getLandBiomeKeys());
            if (!land.isEmpty() && land.stream().allMatch(IrisBiome::isCompatExcluded)) {
                errors.add("Region '" + regionKey + "' has no landBiomes Minecraft " + versionOrUnknown(minecraftVersion)
                        + " can generate; every listed land biome is excluded.");
            }
        }
        return errors;
    }

    private static void collectPlacements(IrisRegistrant registrant, Set<IrisObjectPlacement> out) {
        if (registrant instanceof IrisBiome biome) {
            addPlacements(biome.getObjects(), out);
            return;
        }
        if (registrant instanceof IrisRegion region) {
            addPlacements(region.getObjects(), out);
        }
    }

    private static void addPlacements(Collection<IrisObjectPlacement> placements, Set<IrisObjectPlacement> out) {
        if (placements == null) {
            return;
        }
        for (IrisObjectPlacement placement : placements) {
            if (placement != null) {
                out.add(placement);
            }
        }
    }

    /**
     * Turns gate findings into validation output: an excluded dimension is blocking, and any
     * {@link ContentKeyValidator} warning about a key the gate already reported is dropped so the operator does not
     * read the same missing key twice.
     */
    static void applyCompatFindings(
            String minecraftVersion,
            boolean dimensionExcluded,
            List<CompatFinding> findings,
            List<String> blockingErrors,
            List<String> warnings
    ) {
        if (dimensionExcluded) {
            addDistinct(blockingErrors, List.of(excludedDimensionError(minecraftVersion, findings)));
        }
        if (findings == null || findings.isEmpty() || warnings == null) {
            return;
        }
        // A finding replaces the key check's own warning; other warnings that mention the key stay.
        Set<String> reported = new LinkedHashSet<>();
        for (CompatFinding finding : findings) {
            reported.add("Unknown " + finding.registry().name().toLowerCase(java.util.Locale.ROOT)
                    + " key '" + finding.key() + "'");
        }
        warnings.removeIf(warning -> reported.stream().anyMatch(warning::startsWith));
    }

    /** {@code Pack cannot generate on Minecraft 26.1.2: minecraft:sulfur (block), minecraft:camel (entity)} */
    static String excludedDimensionError(String minecraftVersion, List<CompatFinding> findings) {
        StringBuilder sb = new StringBuilder(96);
        sb.append("Pack cannot generate on Minecraft ").append(versionOrUnknown(minecraftVersion)).append(": ");
        Set<String> reasons = new LinkedHashSet<>();
        if (findings != null) {
            for (CompatFinding finding : findings) {
                reasons.add(finding.key() + " (" + finding.registry().label() + ")");
            }
        }
        if (reasons.isEmpty()) {
            return sb.append("the dimension composes content this server does not have").toString();
        }
        sb.append(String.join(", ", reasons.stream().limit(BLOCKING_REASON_LIMIT).toList()));
        if (reasons.size() > BLOCKING_REASON_LIMIT) {
            sb.append(" +").append(reasons.size() - BLOCKING_REASON_LIMIT).append(" more");
        }
        return sb.toString();
    }

    /**
     * A dimension with {@code requireAllContent} refuses to load when the gate excluded or dropped anything it can
     * reach; content no file of the dimension leads to is left out, and substitutions are declared fallbacks and never
     * count.
     */
    static void applyRequireAllContent(
            String packName,
            Map<String, Set<String>> reachedByRequiringDimension,
            String minecraftVersion,
            List<CompatFinding> findings,
            List<String> blockingErrors
    ) {
        if (reachedByRequiringDimension == null || reachedByRequiringDimension.isEmpty()) {
            return;
        }
        List<CompatFinding> removed = removedContent(findings);
        for (Map.Entry<String, Set<String>> dimension : reachedByRequiringDimension.entrySet()) {
            List<CompatFinding> reached = removed.stream()
                    .filter(finding -> PackContentReach.reaches(dimension.getValue(), finding))
                    .toList();
            if (!reached.isEmpty()) {
                addDistinct(blockingErrors,
                        List.of(missingContentError(packName, dimension.getKey(), minecraftVersion, reached)));
            }
        }
    }

    private static List<CompatFinding> removedContent(List<CompatFinding> findings) {
        if (findings == null) {
            return List.of();
        }
        return findings.stream().filter(finding -> REMOVING_ACTIONS.contains(finding.action())).toList();
    }

    /**
     * {@code Dimension 'overworld' in pack 'overworld' uses requireAllContent and content is unavailable on Minecraft
     * 26.1.2: minecraft:sulfur (block): excluded biome cave/sulfur at layers[0].palette[1] | ...}
     */
    static String missingContentError(
            String packName,
            String dimensionKey,
            String minecraftVersion,
            List<CompatFinding> removed
    ) {
        List<String> keyLines = PackCompatReport.of(removed).keyLines(MISSING_CONTENT_SUBJECTS_PER_KEY);
        return "Dimension '" + dimensionKey + "' in pack '" + packName
                + "' uses requireAllContent and content is unavailable on Minecraft "
                + versionOrUnknown(minecraftVersion) + ": " + String.join(MISSING_CONTENT_KEY_SEPARATOR, keyLines);
    }

    private static String versionOrUnknown(String minecraftVersion) {
        return minecraftVersion == null || minecraftVersion.isBlank() ? "unknown" : minecraftVersion;
    }

    /** Boot listing for a validated pack; empty when the gate found nothing. */
    public static List<String> compatBootLines(PackValidationResult result, String minecraftVersion, int perKeyCap) {
        return compatBootLines(result, minecraftVersion, perKeyCap, PackCommandSyntax.POSITIONAL);
    }

    public static List<String> compatBootLines(PackValidationResult result, String minecraftVersion, int perKeyCap,
                                               PackCommandSyntax syntax) {
        if (result == null || result.getCompatFindings().isEmpty()) {
            return List.of();
        }
        return PackCompatReport.of(result.getCompatFindings())
                .bootLines(result.getPackName(), versionOf(result, minecraftVersion), perKeyCap, syntax);
    }

    /** One-line compat summary appended to the {@code Pack 'x' validated (...)} line; empty when nothing to say. */
    public static String compatSummary(PackValidationResult result, String minecraftVersion) {
        if (result == null || result.getCompatFindings().isEmpty()) {
            return "";
        }
        return PackCompatReport.of(result.getCompatFindings())
                .summaryLine(versionOf(result, minecraftVersion));
    }

    static String versionOf(PackValidationResult result, String minecraftVersion) {
        if (minecraftVersion != null && !minecraftVersion.isBlank()) {
            return minecraftVersion;
        }
        return result.getMinecraftVersion();
    }

    private static Runnable all(List<String> destination, List<String> additions) {
        return () -> destination.addAll(additions);
    }

    private static Runnable distinct(List<String> destination, List<String> additions) {
        return () -> addDistinct(destination, additions);
    }

    private static void addDistinct(List<String> destination, List<String> additions) {
        for (String addition : additions) {
            if (!destination.contains(addition)) {
                destination.add(addition);
            }
        }
    }
}
