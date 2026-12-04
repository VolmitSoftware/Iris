package art.arcane.iris.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Where bootstrap provisioning keeps packs, its marker, its download cache and the compiled world datapack. */
record BootstrapPaths(
        Path dataDirectory,
        Path packsRoot,
        Path bootstrapRoot,
        Path legacyDatapackRoot,
        Path datapacksRoot,
        Path datapackRoot,
        Path markerFile,
        Path cacheRoot
) {
    private static final String WORLD_DATAPACK_DIRECTORY = "iris";

    static BootstrapPaths of(Path dataDirectory, Path levelRoot) {
        Path normalizedData = dataDirectory.toAbsolutePath().normalize();
        Path bootstrapRoot = normalizedData.resolve("bootstrap");
        Path datapacksRoot = levelRoot.toAbsolutePath().normalize().resolve("datapacks");
        return new BootstrapPaths(
                normalizedData,
                normalizedData.resolve("packs"),
                bootstrapRoot,
                bootstrapRoot.resolve("datapack"),
                datapacksRoot,
                datapacksRoot.resolve(WORLD_DATAPACK_DIRECTORY),
                bootstrapRoot.resolve("provisioned.properties"),
                normalizedData.resolve("cache/bootstrap"));
    }

    static Path worldDatapackRoot(Path levelRoot) {
        return levelRoot.toAbsolutePath().normalize().resolve("datapacks").resolve(WORLD_DATAPACK_DIRECTORY);
    }

    void createDirectories() throws IOException {
        Files.createDirectories(packsRoot);
        Files.createDirectories(bootstrapRoot);
        Files.createDirectories(cacheRoot);
        Files.createDirectories(datapacksRoot);
    }

    /** A fresh hidden folder beside the world datapack to compile into before it replaces the datapack. */
    Path compileContainer(String uniqueSuffix) {
        return datapacksRoot.resolve("." + WORLD_DATAPACK_DIRECTORY + "-stage-" + uniqueSuffix);
    }
}
