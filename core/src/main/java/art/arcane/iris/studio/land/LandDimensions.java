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

    /** Reads datapacks for what Iris replaced, so it is not for the server thread. */
    public List<NativeLandDimension> all() {
        return found.entrySet().stream().flatMap(entry -> entry.getValue().or(() -> original(entry.getKey())).stream()).toList();
    }

    private Optional<NativeLandDimension> original(String id) {
        return land.game().originals(id).stream().filter(candidate -> !land.madeByIris(candidate)).findFirst();
    }
}
