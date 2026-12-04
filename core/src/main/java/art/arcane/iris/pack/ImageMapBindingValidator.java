package art.arcane.iris.pack;

import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.image.IrisImageMapMask;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.world.IrisWorldBoundary;

import java.io.File;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static art.arcane.iris.pack.ImageMapKeys.normalized;

/**
 * Checks the image-map bindings a dimension declares, under the world boundary that encloses it: unique keys
 * and applications, resources that exist and fit their application, legends, height ranges, boundary coverage
 * and masks.
 */
final class ImageMapBindingValidator {
    private final Map<String, ImageMapResource> resources;
    private final ImageMapLegendTargets legendTargets;
    private final Set<String> blockingErrors;
    private final Set<String> warnings;

    ImageMapBindingValidator(
            File packFolder,
            IrisData data,
            Map<String, ImageMapResource> resources,
            PlatformRegistries registries,
            Set<String> blockingErrors,
            Set<String> warnings
    ) {
        this.resources = resources;
        this.legendTargets = new ImageMapLegendTargets(packFolder, data, registries, blockingErrors);
        this.blockingErrors = blockingErrors;
        this.warnings = warnings;
    }

    void validate(String dimensionContext, IrisDimension dimension, IrisWorldBoundary enforcedBoundary) {
        Map<String, IrisImageMapBinding> bindings = new LinkedHashMap<>();
        Map<IrisImageMapApplication, String> applications = new EnumMap<>(IrisImageMapApplication.class);
        List<IrisImageMapBinding> declared = dimension.getImageMaps();
        Set<String> regionKeys = allRegionKeys(dimension);
        for (int index = 0; index < declared.size(); index++) {
            IrisImageMapBinding binding = declared.get(index);
            String indexContext = dimensionContext + " imageMaps[" + index + "]";
            if (binding == null) {
                blockingErrors.add(indexContext + " must be an object.");
                continue;
            }
            String key = registerKey(dimensionContext, indexContext, binding, bindings);
            registerApplication(dimensionContext, indexContext, binding, key, applications);
            validateMapReference(new BindingSite(dimensionContext, indexContext, binding, key),
                    dimension, enforcedBoundary, regionKeys);
        }
        for (int index = 0; index < declared.size(); index++) {
            IrisImageMapBinding binding = declared.get(index);
            if (binding != null) {
                validateMasks(dimensionContext, index, binding, bindings);
            }
        }
    }

    private String registerKey(String dimensionContext, String indexContext, IrisImageMapBinding binding,
                               Map<String, IrisImageMapBinding> bindings) {
        String key = normalized(binding.getKey());
        if (key == null) {
            blockingErrors.add(indexContext + ".key must not be blank.");
        } else if (bindings.putIfAbsent(key, binding) != null) {
            blockingErrors.add(dimensionContext + " declares duplicate image-map key '"
                    + key + "'.");
        }
        return key;
    }

    /** Every application but MASK and CUSTOM may be bound once per dimension. */
    private void registerApplication(String dimensionContext, String indexContext, IrisImageMapBinding binding,
                                     String key, Map<IrisImageMapApplication, String> applications) {
        IrisImageMapApplication application = binding.getApplication();
        if (application == null) {
            blockingErrors.add(indexContext + ".application is required.");
            return;
        }
        if (application == IrisImageMapApplication.MASK || application == IrisImageMapApplication.CUSTOM) {
            return;
        }
        String duplicate = applications.putIfAbsent(application, key == null ? indexContext : key);
        if (duplicate != null) {
            blockingErrors.add(dimensionContext + " declares more than one "
                    + application + " image-map binding.");
        }
    }

    private void validateMapReference(BindingSite site, IrisDimension dimension, IrisWorldBoundary enforcedBoundary,
                                      Set<String> regionKeys) {
        String mapKey = normalized(site.binding().getMap());
        if (mapKey == null) {
            blockingErrors.add(site.indexContext() + ".map must not be blank.");
            return;
        }
        ImageMapResource resource = resources.get(mapKey);
        if (resource == null) {
            blockingErrors.add(site.indexContext() + " references missing image-map resource '" + mapKey + "'.");
            return;
        }
        IrisImageMap definition = resource.definition();
        IrisImageMapApplication application = site.binding().getApplication();
        if (definition == null || application == null) {
            return;
        }
        IrisImageMapType type = definition.getType();
        String context = site.dimensionContext() + " image-map '"
                + (site.key() == null ? mapKey : site.key()) + "'";
        if (type != null && !ImageMapPlacementRules.compatible(application, type)) {
            blockingErrors.add(context + " type " + type + " is incompatible with " + application + ".");
        }
        if (application == IrisImageMapApplication.MASK
                && site.binding().getMasks() != null && !site.binding().getMasks().isEmpty()) {
            blockingErrors.add(context + " is a MASK binding and cannot reference additional masks.");
        }
        legendTargets.validate(context, regionKeys, application, definition);
        if (application == IrisImageMapApplication.TERRAIN_HEIGHT) {
            ImageMapPlacementRules.validateTerrainHeightRange(context, dimension, definition, blockingErrors);
        }
        if (resource.compiled() != null && ImageMapPlacementRules.isGenerationApplication(application)) {
            ImageMapPlacementRules.validateBoundaryCoverage(context, enforcedBoundary, definition,
                    resource.compiled(), blockingErrors, warnings);
        }
    }

    private void validateMasks(String dimensionContext, int bindingIndex, IrisImageMapBinding binding,
                               Map<String, IrisImageMapBinding> bindings) {
        if (binding.getMasks() == null) {
            return;
        }
        String bindingKey = normalized(binding.getKey());
        String context = bindingKey == null
                ? dimensionContext + " imageMaps[" + bindingIndex + "]"
                : dimensionContext + " image-map '" + bindingKey + "'";
        for (int maskIndex = 0; maskIndex < binding.getMasks().size(); maskIndex++) {
            IrisImageMapMask mask = binding.getMasks().get(maskIndex);
            String maskContext = context + " masks[" + maskIndex + "]";
            if (mask == null) {
                blockingErrors.add(maskContext + " must be an object.");
                continue;
            }
            validateMaskReference(maskContext, mask, bindings);
            if (mask.getOperation() == null) {
                blockingErrors.add(maskContext + ".operation is required.");
            }
            if (!unitRange(mask.getThreshold())) {
                blockingErrors.add(maskContext + ".threshold must be finite and within 0..1.");
            }
            if (!unitRange(mask.getFalloff())) {
                blockingErrors.add(maskContext + ".falloff must be finite and within 0..1.");
            }
        }
    }

    private void validateMaskReference(String maskContext, IrisImageMapMask mask,
                                       Map<String, IrisImageMapBinding> bindings) {
        String maskKey = normalized(mask.getMap());
        if (maskKey == null) {
            blockingErrors.add(maskContext + ".map must not be blank.");
            return;
        }
        IrisImageMapBinding referenced = bindings.get(maskKey);
        if (referenced == null) {
            blockingErrors.add(maskContext + " references missing MASK binding '" + maskKey + "'.");
        } else if (referenced.getApplication() != IrisImageMapApplication.MASK) {
            blockingErrors.add(maskContext + " references '" + maskKey + "', which is not a MASK binding.");
        }
    }

    /** The dimension's declared regions plus every region a REGION legend targets, sorted. */
    private Set<String> allRegionKeys(IrisDimension dimension) {
        Set<String> regionKeys = new TreeSet<>();
        if (dimension.getRegions() != null) {
            for (String regionKey : dimension.getRegions()) {
                String normalized = normalized(regionKey);
                if (normalized != null) {
                    regionKeys.add(normalized);
                }
            }
        }
        for (IrisImageMapBinding binding : dimension.getImageMaps()) {
            if (binding == null || binding.getApplication() != IrisImageMapApplication.REGION) {
                continue;
            }
            ImageMapResource resource = resources.get(normalized(binding.getMap()));
            if (resource == null || resource.definition() == null) {
                continue;
            }
            for (String target : ImageMapKeys.legendTargets(resource.definition())) {
                String local = ImageMapKeys.localIrisTargetOrNull(target);
                if (local != null) {
                    regionKeys.add(local);
                }
            }
        }
        return regionKeys;
    }

    private static boolean unitRange(double value) {
        return Double.isFinite(value) && value >= 0D && value <= 1D;
    }

    /** One declared binding and how diagnostics name it. */
    private record BindingSite(String dimensionContext, String indexContext, IrisImageMapBinding binding,
                               String key) {
    }
}
