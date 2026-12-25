package terrablender.api;

import java.util.List;

/** Stand-in with the names that {@code LandPlacement} looks for. Without regions it is as if the mod were not there. */
public final class Regions {
    public static List<Region> registered = List.of();

    private Regions() {
    }

    public static List<Region> get(Region.Type type) {
        return registered;
    }
}
