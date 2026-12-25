package terrablender.util;

import terrablender.api.Region;
import terrablender.api.Regions;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public final class LevelUtils {
    private LevelUtils() {
    }

    public static Region.Type getRegionTypeForDimension(Object dimensionType) {
        return Regions.registered.isEmpty() || !dimensionType.toString().contains("minecraft:overworld") ? null : Region.Type.OVERWORLD;
    }
}
