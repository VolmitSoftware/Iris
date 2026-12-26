package art.arcane.iris.studio.land;

import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The dimensions whose land is not from Iris, each as it is loaded or else as the server would load it. */
public final class LandDimensions {
    private final PlatformLand land;
    private final Map<String, Optional<NativeLandDimension>> found = new LinkedHashMap<>();

    /** Server thread only. */
    public LandDimensions(PlatformLand land) {
        this.land = land;
        for (NativeLandDimension dimension : land.game().dimensions()) {
            Optional<NativeLandDimension> own = Optional.of(dimension).filter(candidate -> !land.madeByIris(candidate));
            found.merge(dimension.id(), own, (first, second) -> first.isPresent() ? first : second);
        }
    }

    /** One of {@link #all()} from any thread. */
    public static Optional<NativeLandDimension> find(PlatformLand land, String id) {
        return first(land, land.game().dimensions(id)).or(() -> first(land, land.game().originals(id)));
    }

    /** Reads datapacks for what Iris replaced, so it is not for the server thread. */
    public List<NativeLandDimension> all() {
        return found.entrySet().stream().flatMap(entry -> entry.getValue().or(() -> first(land, land.game().originals(entry.getKey()))).stream()).toList();
    }

    private static Optional<NativeLandDimension> first(PlatformLand land, List<NativeLandDimension> candidates) {
        return candidates.stream().filter(candidate -> !land.madeByIris(candidate)).findFirst();
    }
}
