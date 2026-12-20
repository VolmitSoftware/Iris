package art.arcane.iris.world.history;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** The startup datapack compilers read the authored pack. Keep expected registrations outside disposable worlds. */
public final class StudioBiomeRestarts {
    private StudioBiomeRestarts() {}

    private record Pending(String pack, Map<String, StudioRegistryCapture.ExpectedBiome> biomes) {}

    private static Path directory() {
        return IrisPlatforms.get().dataFolder().toPath().resolve("studio-pending");
    }

    public static void record(Path pack, StudioRegistryCapture capture) {
        try {
            save(directory(), pack.toRealPath().toString(), capture.expected());
        } catch (IOException | RuntimeException failure) {
            IrisLogging.reportError("Could not save pending Studio biome registrations.", failure);
        }
    }

    static synchronized void save(Path directory, String pack,
                                  Map<String, StudioRegistryCapture.ExpectedBiome> expected) throws IOException {
        Path file = directory.resolve(UUID.nameUUIDFromBytes(pack.getBytes(StandardCharsets.UTF_8)) + ".json");
        if (expected.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, ".pending-", ".tmp");
        try {
            Files.writeString(temp, new Gson().toJson(new Pending(pack, expected)));
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void verifyAtStartup() {
        try {
            Path dir = directory();
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
            var registry = IrisPlatforms.get().registries().generationRegistry();
            try (var files = Files.newDirectoryStream(dir, "*.json")) {
                for (Path file : files) {
                    try {
                        var missing = verify(file, registry);
                        if (!missing.isEmpty()) IrisLogging.warn("Studio biome registrations still pending in "
                                + file + ": " + missing);
                    } catch (IOException | RuntimeException failure) {
                        IrisLogging.reportError("Could not verify Studio biome registrations in " + file, failure);
                    }
                }
            }
        } catch (IOException | RuntimeException failure) {
            IrisLogging.reportError("Could not check pending Studio biome registrations.", failure);
        }
    }

    static synchronized Map<String, String> verify(Path file, PlatformGenerationRegistry registry) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid pending biome file");
        Pending pending = new Gson().fromJson(Files.readString(file), Pending.class);
        var remaining = new TreeMap<>(pending.biomes());
        var missing = new TreeMap<String, String>();
        for (var entry : pending.biomes().entrySet()) {
            var expected = entry.getValue();
            var key = new GenerationRegistryContract.PhysicalResourceKey(
                    GenerationRegistryContractFactory.BIOME_REGISTRY, expected.key());
            PlatformGenerationRegistry.Definition loaded;
            try {
                loaded = registry.generatedDefinition(key.registryKey(), key.resourceKey());
            } catch (RuntimeException unavailable) {
                missing.put(entry.getKey(), expected.key());
                continue;
            }
            if (loaded != null && loaded.encoding() == PlatformGenerationRegistry.Encoding.JSON
                    && expected.fingerprint().equals(GenerationRegistryContractFactory.fingerprintDefinition(
                            key, loaded, "generated"))) {
                remaining.remove(entry.getKey());
            } else {
                missing.put(entry.getKey(), expected.key());
            }
        }
        if (remaining.size() != pending.biomes().size()) save(file.getParent(), pending.pack(), remaining);
        return missing;
    }
}
