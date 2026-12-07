package art.arcane.iris.world;

import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/** Where a level keeps the storage of each dimension: {@code <level>/dimensions/<namespace>/<key>}. */
public final class DimensionStorageLayout {
    private static final String DIMENSIONS_DIRECTORY = "dimensions";

    private DimensionStorageLayout() {
    }

    public static Optional<WorldSlotKey> keyOf(File levelRoot, File dimensionRoot) {
        Path dimensionsPath = Objects.requireNonNull(levelRoot, "levelRoot")
                .toPath()
                .toAbsolutePath()
                .normalize()
                .resolve(DIMENSIONS_DIRECTORY);
        Path worldPath = Objects.requireNonNull(dimensionRoot, "dimensionRoot")
                .toPath()
                .toAbsolutePath()
                .normalize();
        if (!worldPath.startsWith(dimensionsPath)) {
            return Optional.empty();
        }

        Path relative = dimensionsPath.relativize(worldPath);
        if (relative.getNameCount() < 2) {
            return Optional.empty();
        }

        String namespace = relative.getName(0).toString();
        String key = relative.subpath(1, relative.getNameCount()).toString().replace(File.separatorChar, '/');
        return WorldSlotKey.ifValid(namespace, key);
    }
}
