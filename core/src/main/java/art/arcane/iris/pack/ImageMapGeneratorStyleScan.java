package art.arcane.iris.pack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapOutOfBounds;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static art.arcane.iris.pack.ImageMapKeys.normalized;

/**
 * Finds every generator style reachable from a dimension, through its regions, biomes, generators and
 * expressions, and checks the image map each style samples: it must exist, be scalar, and not demand
 * proven bounds.
 */
final class ImageMapGeneratorStyleScan {
    private static final String DEFAULT_GENERATOR = "default";

    private final IrisData data;
    private final Map<String, ImageMapResource> resources;
    private final Set<String> blockingErrors;

    ImageMapGeneratorStyleScan(IrisData data, Map<String, ImageMapResource> resources, Set<String> blockingErrors) {
        this.data = data;
        this.resources = resources;
        this.blockingErrors = blockingErrors;
    }

    void validate(String dimensionKey, IrisDimension dimension) {
        Map<String, Object> roots = new TreeMap<>();
        roots.put("Dimension '" + dimensionKey + "'", dimension);
        for (IrisRegion region : dimension.getAllRegions(() -> data)) {
            if (region != null && normalized(region.getLoadKey()) != null) {
                roots.put("Region '" + region.getLoadKey() + "' reachable from dimension '" + dimensionKey + "'", region);
            }
        }
        Set<String> generatorKeys = addBiomeRoots(dimensionKey, dimension, roots);
        addGeneratorRoots(dimensionKey, generatorKeys, roots);
        Set<String> visitedExpressions = new TreeSet<>();
        Set<String> availableExpressionKeys = new TreeSet<>(Arrays.asList(
                data.getExpressionLoader().getPossibleKeys()));
        for (Map.Entry<String, Object> entry : roots.entrySet()) {
            JSONObject root = new JSONObject(data.getGson().toJson(entry.getValue()));
            scan(entry.getKey(), root, availableExpressionKeys, visitedExpressions);
        }
    }

    /** Adds each reachable biome as a root and returns the generator keys the biomes link. */
    private Set<String> addBiomeRoots(String dimensionKey, IrisDimension dimension, Map<String, Object> roots) {
        Set<String> generatorKeys = new TreeSet<>();
        for (IrisBiome biome : dimension.getReachableBiomes(() -> data)) {
            if (biome == null || normalized(biome.getLoadKey()) == null) {
                continue;
            }
            roots.put("Biome '" + biome.getLoadKey() + "' reachable from dimension '" + dimensionKey + "'", biome);
            if (biome.getGenerators() == null) {
                continue;
            }
            for (IrisBiomeGeneratorLink link : biome.getGenerators()) {
                if (link == null) {
                    continue;
                }
                String generatorKey = normalized(link.getGenerator());
                generatorKeys.add(generatorKey == null ? DEFAULT_GENERATOR : generatorKey);
            }
        }
        return generatorKeys;
    }

    private void addGeneratorRoots(String dimensionKey, Set<String> generatorKeys, Map<String, Object> roots) {
        Set<String> availableGeneratorKeys = new TreeSet<>(Arrays.asList(
                data.getGeneratorLoader().getPossibleKeys()));
        for (String generatorKey : generatorKeys) {
            if (!availableGeneratorKeys.contains(generatorKey)) {
                continue;
            }
            IrisGenerator generator = data.getGeneratorLoader().load(generatorKey, false);
            if (generator != null) {
                roots.put("Generator '" + generatorKey + "' reachable from dimension '" + dimensionKey + "'", generator);
            }
        }
    }

    private void scan(String path, Object value, Set<String> availableExpressionKeys, Set<String> visitedExpressions) {
        if (value instanceof JSONObject object) {
            if (isGeneratorStyleObject(object)) {
                validateStyleReference(path, object);
                scanReferencedExpression(path, object, availableExpressionKeys, visitedExpressions);
            }
            Set<String> keys = new TreeSet<>(object.keySet());
            for (String key : keys) {
                scan(path + "." + key, object.opt(key), availableExpressionKeys, visitedExpressions);
            }
            return;
        }
        if (value instanceof JSONArray array) {
            for (int index = 0; index < array.length(); index++) {
                scan(path + "[" + index + "]", array.opt(index), availableExpressionKeys, visitedExpressions);
            }
        }
    }

    /** Scans each expression once, from the first style that references it. */
    private void scanReferencedExpression(String path, JSONObject style, Set<String> availableExpressionKeys,
                                          Set<String> visitedExpressions) {
        String expressionKey = normalized(style.optString("expression", null));
        if (expressionKey == null || !availableExpressionKeys.contains(expressionKey)
                || !visitedExpressions.add(expressionKey)) {
            return;
        }
        IrisExpression expression = data.getExpressionLoader().load(expressionKey, false);
        if (expression != null) {
            JSONObject expressionRoot = new JSONObject(data.getGson().toJson(expression));
            scan("Expression '" + expressionKey + "' reachable from " + path,
                    expressionRoot, availableExpressionKeys, visitedExpressions);
        }
    }

    private static boolean isGeneratorStyleObject(JSONObject object) {
        return object.has("cellularFrequency")
                && object.has("cellularZoom")
                && object.has("zoom")
                && object.has("cacheSize");
    }

    private void validateStyleReference(String context, JSONObject style) {
        if (!style.has("imageMap")) {
            return;
        }
        String mapKey = normalized(style.optString("imageMap", null));
        if (mapKey == null) {
            blockingErrors.add(context + " generator style imageMap must not be blank.");
            return;
        }
        ImageMapResource resource = resources.get(mapKey);
        if (resource == null) {
            blockingErrors.add(context + " generator style references missing image-map resource '" + mapKey + "'.");
            return;
        }
        IrisImageMap definition = resource.definition();
        if (definition == null || definition.getType() == null) {
            return;
        }
        if (definition.getType() == IrisImageMapType.COLOR_MAP) {
            blockingErrors.add(context + " generator style image-map '" + mapKey
                    + "' must use a scalar map type, not COLOR_MAP.");
        }
        if (definition.getOutOfBounds() == IrisImageMapOutOfBounds.ERROR) {
            blockingErrors.add(context + " generator style image-map '" + mapKey
                    + "' cannot use outOfBounds=ERROR because its transformed sampling domain cannot be proven finite;"
                    + " use FALLBACK, CLAMP, REPEAT, or MIRROR.");
        }
    }
}
