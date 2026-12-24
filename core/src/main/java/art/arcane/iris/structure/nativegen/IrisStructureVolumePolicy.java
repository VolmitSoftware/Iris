package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.structure.StructureVolumePolicy;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Decides which native structures the volume search looks at. Paper's default structure state lists every structure set
 * in the registry, and a candidate reads whole terrain columns before Minecraft checks its biome, so structures without
 * a biome in the dimension are left out here.
 */
public final class IrisStructureVolumePolicy implements StructureVolumePolicy<Engine, NativeStructureStartPlan> {
    private static final Set<String> WARNED_RESOLUTION_FAILURES = ConcurrentHashMap.newKeySet();

    private final Function<String, ? extends Collection<String>> biomeFilters;
    private final Map<String, Set<String>> startBiomes = new ConcurrentHashMap<>();

    /**
     * @param biomeFilters the registered biome keys a structure key may start in, fixed while the world is loaded
     */
    public IrisStructureVolumePolicy(Function<String, ? extends Collection<String>> biomeFilters) {
        this.biomeFilters = Objects.requireNonNull(biomeFilters, "Structure biome filters");
    }

    @Override
    public List<NativeStructureStartPlan> plansAt(Engine engine, int chunkX, int chunkZ) {
        return NativeStructurePlacementPlanner.plansAt(engine, chunkX, chunkZ);
    }

    @Override
    public IrisNativeStructureDecision decisionFor(Engine engine, NativeStructureStartPlan plan) {
        return NativeStructurePlacementPlanner.decisionFor(plan);
    }

    @Override
    public IrisNativeStructureDecision resolve(Engine engine, String structureKey, boolean underground) {
        IrisNativeStructureDecision decision = NativeStructureGenerationPolicy.resolve(engine, structureKey, underground);
        return !decision.generate() || canStart(engine, structureKey)
                ? decision : decision.withStatus(NativeStructureGenerationStatus.NO_BIOME);
    }

    private boolean canStart(Engine engine, String structureKey) {
        Set<String> biomes = startBiomes.computeIfAbsent(structureKey, (String key) -> Set.copyOf(biomeFilters.apply(key)));
        return !Collections.disjoint(biomes, engine.getDimension().getStructureBiomeKeys(engine));
    }

    @Override
    public int surfaceHeight(Engine engine, int blockX, int blockZ) {
        return Engine.hostHeight(engine, blockX, blockZ, true) + engine.getMinHeight();
    }

    @Override
    public void warn(String structureKey, Throwable error) {
        if (WARNED_RESOLUTION_FAILURES.add(structureKey)) {
            IrisLogging.reportError("Native structure volume resolution failed for '" + structureKey
                    + "'; objects will not be vetoed against it.", error);
        }
    }
}
