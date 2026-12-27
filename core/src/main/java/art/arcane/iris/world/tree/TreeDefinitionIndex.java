package art.arcane.iris.world.tree;

import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class TreeDefinitionIndex {
    private final Set<String> explicitObjectKeys;
    private final Set<String> proceduralTreeKeys;

    private TreeDefinitionIndex(Set<String> explicitObjectKeys, Set<String> proceduralTreeKeys) {
        this.explicitObjectKeys = Set.copyOf(explicitObjectKeys);
        this.proceduralTreeKeys = Set.copyOf(proceduralTreeKeys);
    }

    public static TreeDefinitionIndex build(Engine engine) {
        Set<String> explicitObjectKeys = new HashSet<>();
        Set<String> proceduralTreeKeys = new HashSet<>();

        for (IrisRegion region : engine.getDimension().getAllRegions(engine)) {
            if (region == null) {
                continue;
            }
            collectPlacements(region.placements(), explicitObjectKeys);
        }

        for (IrisBiome biome : engine.getDimension().getReachableBiomes(engine)) {
            if (biome == null) {
                continue;
            }
            collectPlacements(biome.placements(), explicitObjectKeys);
            collectPlacements(biome.getIslandPlacements(engine.getData()), explicitObjectKeys);
        }

        UpperDimensionContext upper = UpperDimensionContext.placingObjects(engine);
        if (upper != null) {
            upper.objectHosts().forEach(host -> collectPlacements(host.placements(), explicitObjectKeys));
        }

        if (engine.getData() != null && engine.getData().getObjectLoader() instanceof ObjectResourceLoader loader) {
            for (String key : loader.procedural().definitionKeys()) {
                loader.procedural().variants(key).ifPresent(pool -> {
                    if (pool.isTree() || explicitObjectKeys.contains(key)) {
                        for (int i = 0; i < pool.variantCount(); i++) proceduralTreeKeys.add(pool.variantKey(i));
                    }
                });
            }
        }
        return new TreeDefinitionIndex(explicitObjectKeys, proceduralTreeKeys);
    }

    public boolean isTreeMarker(String marker) {
        StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode(marker);
        if (decoded == null || decoded.structureAware()) {
            return false;
        }

        String objectKey = decoded.objectKey();
        if (objectKey.startsWith("procedural/")) {
            return proceduralTreeKeys.contains(objectKey);
        }
        return objectKey.startsWith("trees/") || explicitObjectKeys.contains(objectKey);
    }

    private static void collectPlacements(List<IrisObjectPlacement> placements, Set<String> objectKeys) {
        for (IrisObjectPlacement placement : placements) {
            if (placement.getTrees() == null
                    || placement.getTrees().isEmpty()
                    || placement.getPlace() == null) {
                continue;
            }
            for (String objectKey : placement.getPlace()) {
                if (objectKey != null && !objectKey.isBlank()) {
                    objectKeys.add(objectKey);
                }
            }
        }
    }
}
