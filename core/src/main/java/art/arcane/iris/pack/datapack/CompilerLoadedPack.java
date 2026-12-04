package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;

import java.util.ArrayList;
import java.util.List;

/** Every dimension of the pack, or none with the reason when any of them cannot load; never part of a pack. */
record CompilerLoadedPack(List<String> dimensionKeys, List<IrisDimension> dimensions, String refusal) {
    static CompilerLoadedPack load(IrisData data) {
        ResourceLoader<IrisDimension> loader = data.getDimensionLoader();
        String[] possibleKeys = loader.getPossibleKeys();
        if (possibleKeys == null || possibleKeys.length == 0) {
            return refused(List.of(), "it has no dimension definitions");
        }
        List<String> dimensionKeys = List.of(possibleKeys);
        List<IrisDimension> loaded = new ArrayList<>();
        for (String key : dimensionKeys) {
            IrisDimension dimension;
            try {
                dimension = loader.load(key);
            } catch (RuntimeException failure) {
                return refused(dimensionKeys, "its dimension '" + key + "' failed to load: " + failure.getMessage());
            }
            if (dimension == null) {
                return refused(dimensionKeys, "its dimension '" + key + "' failed to load; the error above says why");
            }
            loaded.add(dimension);
        }
        return new CompilerLoadedPack(dimensionKeys, List.copyOf(loaded), null);
    }

    static CompilerLoadedPack refused(List<String> dimensionKeys, String refusal) {
        return new CompilerLoadedPack(dimensionKeys, List.of(), refusal);
    }

    boolean loads() {
        return refusal == null;
    }
}
