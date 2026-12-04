package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.loading.IrisData;

/** The biome and the region a dimension pins its columns to, when its pack names ones that are not excluded. */
public final class DimensionFocus {
    private DimensionFocus() {
    }

    public static IrisBiome biome(IrisDimension dimension, IrisData data) {
        if (isUnset(dimension.getFocus())) {
            return null;
        }
        IrisBiome focus = data.getBiomeLoader().load(dimension.getFocus());
        return focus == null || focus.isCompatExcluded() ? null : focus;
    }

    public static IrisRegion region(IrisDimension dimension, IrisData data) {
        if (isUnset(dimension.getFocusRegion())) {
            return null;
        }
        IrisRegion focus = data.getRegionLoader().load(dimension.getFocusRegion());
        return focus == null || focus.isCompatExcluded() ? null : focus;
    }

    private static boolean isUnset(String key) {
        return key == null || key.trim().isEmpty();
    }
}
