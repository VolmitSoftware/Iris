package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;

/** The regions and biomes whose hydrology policies shape water vegetation and shore bands; none while hydrology is off. */
record HydrologyPolicies(boolean enabled, KList<IrisRegion> regions, KList<IrisBiome> biomes) {
    static HydrologyPolicies of(Engine engine, HydrologyRuntime hydrology) {
        if (!hydrology.enabled()) {
            return new HydrologyPolicies(false, new KList<>(), new KList<>());
        }
        return new HydrologyPolicies(true, engine.getDimension().getAllRegions(engine), engine.getDimension().getReachableBiomes(engine));
    }

    HydrologyVegetationSource vegetation(IrisDimension dimension, HydrologyRuntime hydrology, IrisData data) {
        return enabled ? HydrologyVegetationSource.create(dimension, hydrology.settings(), data, regions, biomes)
                : HydrologyVegetationSource.NONE;
    }

    boolean bandShores(IrisDimension dimension) {
        return enabled && HydrologyShoreBiomes.banded(dimension, regions, biomes);
    }
}
