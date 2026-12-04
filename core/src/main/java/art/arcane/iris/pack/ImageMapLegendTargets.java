package art.arcane.iris.pack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

import static art.arcane.iris.pack.PackValidationIo.failureMessage;
import static art.arcane.iris.pack.ImageMapKeys.localIrisTarget;
import static art.arcane.iris.pack.ImageMapKeys.resourceFile;

/**
 * Checks that every target of a color-map legend exists for its application: biomes with exactly one region
 * role, regions, or surface blocks the live registry knows.
 */
final class ImageMapLegendTargets {
    private final File packFolder;
    private final IrisData data;
    private final PlatformRegistries registries;
    private final Set<String> blockingErrors;

    ImageMapLegendTargets(File packFolder, IrisData data, PlatformRegistries registries, Set<String> blockingErrors) {
        this.packFolder = packFolder;
        this.data = data;
        this.registries = registries;
        this.blockingErrors = blockingErrors;
    }

    void validate(String context, Set<String> regionKeys, IrisImageMapApplication application,
                  IrisImageMap definition) {
        if (definition.getType() != IrisImageMapType.COLOR_MAP) {
            return;
        }
        Set<String> targets = ImageMapKeys.legendTargets(definition);
        if (application == IrisImageMapApplication.BIOME) {
            validateBiomeTargets(context, regionKeys, targets);
        } else if (application == IrisImageMapApplication.REGION) {
            validateRegionTargets(context, targets);
        } else if (application == IrisImageMapApplication.SURFACE_BLOCK && registries != null) {
            validateSurfaceBlockTargets(context, targets);
        }
    }

    private void validateBiomeTargets(String context, Set<String> regionKeys, Set<String> targets) {
        for (String target : targets) {
            String local = localIrisTarget(context, "biome", target, blockingErrors);
            if (local == null) {
                continue;
            }
            File biomeFile = resourceFile(packFolder, "biomes", local);
            IrisBiome biome = data.getBiomeLoader().load(local, false);
            if (biomeFile == null || !biomeFile.isFile() || biome == null) {
                blockingErrors.add(context + " references missing or invalid biome target '" + target + "'.");
                continue;
            }
            validateBiomeRole(context, regionKeys, local);
        }
    }

    private void validateRegionTargets(String context, Set<String> targets) {
        for (String target : targets) {
            String local = localIrisTarget(context, "region", target, blockingErrors);
            if (local == null) {
                continue;
            }
            File regionFile = resourceFile(packFolder, "regions", local);
            if (regionFile == null || !regionFile.isFile() || PackValidationIo.readJson(regionFile) == null) {
                blockingErrors.add(context + " references missing or invalid region target '" + target + "'.");
            }
        }
    }

    private void validateSurfaceBlockTargets(String context, Set<String> targets) {
        for (String target : targets) {
            try {
                NativeBlockState block = registries.blockOrNull(target, false);
                if (block == null) {
                    blockingErrors.add(context + " references unknown surface block target '" + target + "'.");
                }
            } catch (Exception error) {
                IrisLogging.reportError("Could not validate image-map surface block target '" + target + "'.", error);
                blockingErrors.add(context + " could not validate surface block target '" + target
                        + "': " + failureMessage(error) + ".");
            }
        }
        for (String issue : ContentKeyValidator.validateBlockStateProperties(registries, targets)) {
            blockingErrors.add(context + " surface block target is invalid: " + issue + ".");
        }
    }

    private void validateBiomeRole(String context, Set<String> regionKeys, String biomeKey) {
        Set<String> roles = new LinkedHashSet<>();
        for (String regionKey : regionKeys) {
            File regionFile = resourceFile(packFolder, "regions", regionKey);
            JSONObject region = regionFile == null ? null : PackValidationIo.readJson(regionFile);
            if (region == null) {
                continue;
            }
            collectRole(region, "landBiomes", "LAND", biomeKey, roles);
            collectRole(region, "seaBiomes", "SEA", biomeKey, roles);
            collectRole(region, "shoreBiomes", "SHORE", biomeKey, roles);
        }
        if (roles.size() != 1) {
            blockingErrors.add(context + " biome target '" + biomeKey
                    + "' must occur in exactly one landBiomes, seaBiomes, or shoreBiomes role; found "
                    + roles + ".");
        }
    }

    private static void collectRole(
            JSONObject region,
            String field,
            String role,
            String biomeKey,
            Set<String> roles
    ) {
        JSONArray values = region.optJSONArray(field);
        if (values == null) {
            return;
        }
        for (int index = 0; index < values.length(); index++) {
            if (biomeKey.equals(values.optString(index, null))) {
                roles.add(role);
                return;
            }
        }
    }
}
