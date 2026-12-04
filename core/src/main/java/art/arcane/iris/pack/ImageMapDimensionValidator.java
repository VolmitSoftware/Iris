package art.arcane.iris.pack;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionStack;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static art.arcane.iris.pack.ImageMapKeys.normalized;

/**
 * Validates the image maps of every pack dimension. A dimension used as another's upper dimension or stack
 * layer is checked under each host's world boundary, since that is the boundary it generates within.
 */
final class ImageMapDimensionValidator {
    private static final String NO_UPPER_DIMENSION = "none";

    private final File packFolder;
    private final IrisData data;
    private final ImageMapBindingValidator bindings;
    private final ImageMapGeneratorStyleScan generatorStyles;
    private final Set<String> blockingErrors;

    ImageMapDimensionValidator(
            File packFolder,
            IrisData data,
            ImageMapBindingValidator bindings,
            ImageMapGeneratorStyleScan generatorStyles,
            Set<String> blockingErrors
    ) {
        this.packFolder = packFolder;
        this.data = data;
        this.bindings = bindings;
        this.generatorStyles = generatorStyles;
        this.blockingErrors = blockingErrors;
    }

    void validate(File[] dimensionFiles) {
        Map<String, IrisDimension> dimensions = new LinkedHashMap<>();
        Set<String> bindingReadyDimensions = new LinkedHashSet<>();
        loadDimensions(dimensionFiles, dimensions, bindingReadyDimensions);
        Map<String, List<Map.Entry<String, IrisDimension>>> upperParents = new TreeMap<>();
        Map<String, List<Map.Entry<String, IrisDimension>>> stackParents = new TreeMap<>();
        for (Map.Entry<String, IrisDimension> entry : dimensions.entrySet()) {
            indexHosts(entry, upperParents, stackParents);
        }
        for (Map.Entry<String, IrisDimension> entry : dimensions.entrySet()) {
            if (bindingReadyDimensions.contains(entry.getKey())) {
                validateUnderHosts(entry, upperParents.get(entry.getKey()), stackParents.get(entry.getKey()));
            }
        }
    }

    /** Loads each dimension in path order, checking its image-map list and the generator styles it reaches. */
    private void loadDimensions(File[] dimensionFiles, Map<String, IrisDimension> dimensions,
                                Set<String> bindingReadyDimensions) {
        File[] sortedFiles = Arrays.copyOf(dimensionFiles, dimensionFiles.length);
        Arrays.sort(sortedFiles, (File first, File second) -> first.getPath().compareTo(second.getPath()));
        File dimensionsFolder = new File(packFolder, PackValidator.DIMENSIONS_FOLDER);
        for (File dimensionFile : sortedFiles) {
            String dimensionKey = PackValidationIo.deriveKey(dimensionsFolder, dimensionFile);
            JSONObject raw = PackValidationIo.readJson(dimensionFile);
            if (raw == null) {
                continue;
            }
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey, false);
            if (dimension == null) {
                continue;
            }
            dimensions.put(dimensionKey, dimension);
            if (bindingsReadable(dimensionKey, raw, dimension)) {
                bindingReadyDimensions.add(dimensionKey);
            }
            generatorStyles.validate(dimensionKey, dimension);
        }
    }

    private boolean bindingsReadable(String dimensionKey, JSONObject raw, IrisDimension dimension) {
        if (!raw.has("imageMaps")) {
            return true;
        }
        JSONArray rawBindings = raw.optJSONArray("imageMaps");
        if (rawBindings == null) {
            blockingErrors.add("Dimension '" + dimensionKey + "' imageMaps must be an array.");
            return false;
        }
        if (dimension.getImageMaps() == null) {
            blockingErrors.add("Dimension '" + dimensionKey
                    + "' imageMaps is invalid and could not be parsed.");
            return false;
        }
        return true;
    }

    private static void indexHosts(
            Map.Entry<String, IrisDimension> entry,
            Map<String, List<Map.Entry<String, IrisDimension>>> upperParents,
            Map<String, List<Map.Entry<String, IrisDimension>>> stackParents
    ) {
        String upperKey = normalized(entry.getValue().getUpperDimension());
        if (upperKey != null && !upperKey.equalsIgnoreCase(NO_UPPER_DIMENSION)) {
            upperParents.computeIfAbsent(upperKey, ignored -> new ArrayList<>()).add(entry);
        }
        IrisDimensionStack stack = entry.getValue().getDimensionStack();
        if (stack == null || stack.getDimensions() == null) {
            return;
        }
        Set<String> stackKeys = new LinkedHashSet<>();
        for (String stackKey : stack.getDimensions()) {
            String normalizedKey = normalized(stackKey);
            if (normalizedKey == null || normalizedKey.equals(entry.getKey())
                    || !stackKeys.add(normalizedKey)) {
                continue;
            }
            stackParents.computeIfAbsent(normalizedKey, ignored -> new ArrayList<>()).add(entry);
        }
    }

    /** A hosted dimension is checked under its own boundary only when it declares one. */
    private void validateUnderHosts(
            Map.Entry<String, IrisDimension> entry,
            List<Map.Entry<String, IrisDimension>> parents,
            List<Map.Entry<String, IrisDimension>> stackHosts
    ) {
        String dimensionContext = "Dimension '" + entry.getKey() + "'";
        IrisDimension dimension = entry.getValue();
        boolean hasUpperParents = parents != null && !parents.isEmpty();
        boolean hasStackHosts = stackHosts != null && !stackHosts.isEmpty();
        if (!hasUpperParents && !hasStackHosts || dimension.getWorldBoundary() != null) {
            bindings.validate(dimensionContext, dimension, dimension.getWorldBoundary());
        }
        if (hasUpperParents) {
            validateUnderEach(parents, entry.getKey(), " upper dimension '", dimension);
        }
        if (hasStackHosts) {
            validateUnderEach(stackHosts, entry.getKey(), " dimension stack layer '", dimension);
        }
    }

    private void validateUnderEach(List<Map.Entry<String, IrisDimension>> hosts, String dimensionKey, String role,
                                   IrisDimension dimension) {
        hosts.sort(Map.Entry.comparingByKey());
        for (Map.Entry<String, IrisDimension> host : hosts) {
            IrisWorldBoundary hostBoundary = host.getValue().getWorldBoundary();
            bindings.validate("Dimension '" + host.getKey() + "'" + role + dimensionKey + "'", dimension,
                    hostBoundary);
        }
    }
}
