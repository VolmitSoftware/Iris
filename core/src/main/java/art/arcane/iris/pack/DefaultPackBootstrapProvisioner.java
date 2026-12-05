package art.arcane.iris.pack;

import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.pack.datapack.IrisDatapackCompiler;
import art.arcane.iris.world.lifecycle.BukkitStartupPaths;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.IDataFixer;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class DefaultPackBootstrapProvisioner {
    private static final List<PackSpec> DEFAULT_PACKS = List.of();
    private static final long MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L;
    private static final AtomicBoolean PROVISIONED_THIS_STARTUP = new AtomicBoolean(false);
    private static final AtomicReference<String> PROVISIONED_COMPILER_INPUT_FINGERPRINT =
            new AtomicReference<>("");

    private DefaultPackBootstrapProvisioner() {
    }

    static List<PackSpec> defaultPacks() {
        return DEFAULT_PACKS;
    }

    public static ProvisionResult provision(BootstrapRequest request) throws IOException {
        Path dataDirectory = request.dataDirectory();
        Consumer<String> feedback = request.feedback();
        BukkitStartupPaths startupPaths = request.startupPaths();
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(feedback, "feedback");
        BukkitStartupPaths requiredStartupPaths = Objects.requireNonNull(startupPaths, "startupPaths");
        Path levelRoot = requiredStartupPaths.levelRoot();
        List<IrisGeneratorBinding> bindings = BukkitWorldConfiguration.readIrisGeneratorBindings(
                requiredStartupPaths.bukkitConfiguration().toFile(),
                levelId(levelRoot),
                requiredStartupPaths.levelRoot()
        );
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .build();
        ProvisionOptions options = new ProvisionOptions(
                DEFAULT_PACKS,
                bindings,
                client,
                Clock.systemUTC(),
                Duration.ofMinutes(30),
                Duration.ofSeconds(45),
                3,
                Duration.ofMillis(250),
                MAX_ARCHIVE_BYTES,
                levelRoot,
                request.dataVersion()
        );
        return provision(dataDirectory, feedback, options);
    }

    public static boolean isProvisioned(Path dataDirectory) {
        if (dataDirectory == null) {
            return false;
        }
        try {
            BukkitStartupPaths startupPaths = BukkitStartupPaths.resolveCurrent();
            List<IrisGeneratorBinding> bindings = BukkitWorldConfiguration.readIrisGeneratorBindings(
                    startupPaths.bukkitConfiguration().toFile(),
                    levelId(startupPaths.levelRoot()),
                    startupPaths.levelRoot()
            );
            return isProvisioned(dataDirectory, startupPaths.levelRoot(), DEFAULT_PACKS, bindings);
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    static boolean isProvisioned(
            Path dataDirectory,
            Path levelRoot,
            List<PackSpec> requiredPacks,
            List<IrisGeneratorBinding> bindings
    ) {
        try {
            BootstrapPaths paths = BootstrapPaths.of(dataDirectory, levelRoot);
            Path datapackRoot = paths.datapackRoot();
            Path markerFile = paths.markerFile();
            if (!Files.isRegularFile(markerFile) || !BootstrapLayout.isDatapackRoot(datapackRoot)) {
                return false;
            }
            Properties marker = BootstrapFiles.loadProperties(markerFile);
            if (!Integer.toString(BootstrapMarker.SCHEMA).equals(marker.getProperty("schema"))) {
                return false;
            }
            IDataFixer fixer = DataVersion.forPlatform(IrisPlatforms.live()).get();
            if (fixer == null
                    || !IrisDatapackCompiler.compilerIdentity(fixer)
                    .equals(marker.getProperty("compilerIdentity"))) {
                return false;
            }
            for (PackSpec spec : requiredPacks) {
                if (!isPackAsRecorded(paths.packsRoot().resolve(spec.key()), spec, marker)) {
                    return false;
                }
            }
            List<File> packRoots = IrisDatapackCompiler.collectPackRoots(
                    paths.dataDirectory(),
                    levelRoot.toAbsolutePath().normalize()
            );
            return BootstrapFingerprints.directoryFingerprint(datapackRoot).equals(marker.getProperty("datapackFingerprint"))
                    && datapackRoot.toString().equals(marker.getProperty("datapackPath"))
                    && BootstrapFingerprints.packRootsFingerprint(packRoots).equals(marker.getProperty("aggregateFingerprint"))
                    && IrisDatapackCompiler.computeInputFingerprint(
                            packRoots,
                            bindings,
                            fixer,
                            false
                    ).equals(marker.getProperty("compilerInputFingerprint"));
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    private static boolean isPackAsRecorded(Path packRoot, PackSpec spec, Properties marker) throws IOException {
        return BootstrapLayout.isPackRoot(packRoot, spec)
                && spec.source().toString().equals(marker.getProperty(BootstrapMarker.key(spec, "source")))
                && spec.requiredDimension().equals(marker.getProperty(BootstrapMarker.key(spec, "requiredDimension")))
                && BootstrapFingerprints.directoryFingerprint(packRoot).equals(marker.getProperty(BootstrapMarker.key(spec, "fingerprint")));
    }

    public static boolean wasProvisionedThisStartup() {
        return PROVISIONED_THIS_STARTUP.get();
    }

    public static String compilerInputFingerprintThisStartup() {
        return PROVISIONED_COMPILER_INPUT_FINGERPRINT.get();
    }

    static ProvisionResult provision(Path dataDirectory, Consumer<String> feedback, ProvisionOptions options) throws IOException {
        PROVISIONED_THIS_STARTUP.set(false);
        PROVISIONED_COMPILER_INPUT_FINGERPRINT.set("");
        BootstrapPaths paths = BootstrapPaths.of(dataDirectory, options.levelRoot());
        return new BootstrapProvisioning(paths, feedback, options, DefaultPackBootstrapProvisioner::markProvisioned).run();
    }

    private static void markProvisioned(String compilerInputFingerprint) {
        PROVISIONED_COMPILER_INPUT_FINGERPRINT.set(compilerInputFingerprint);
        PROVISIONED_THIS_STARTUP.set(true);
    }

    public static Path resolveLevelRoot(Path serverRoot) throws IOException {
        return BukkitStartupPaths.resolve(serverRoot).levelRoot();
    }

    static Path worldDatapackRoot(Path levelRoot) {
        return BootstrapPaths.worldDatapackRoot(levelRoot);
    }

    private static String levelId(Path levelRoot) throws IOException {
        Path fileName = Objects.requireNonNull(levelRoot, "levelRoot").getFileName();
        if (fileName == null || fileName.toString().isBlank()) {
            throw new IOException("Configured level root has no Paper startup level id: " + levelRoot);
        }
        return fileName.toString();
    }

    public enum ProvisionStatus {
        INSTALLED,
        UPDATED,
        UNCHANGED
    }

    public record ProvisionResult(Map<String, Path> packRoots, Path datapackRoot, ProvisionStatus status) {
        public ProvisionResult {
            packRoots = Map.copyOf(Objects.requireNonNull(packRoots, "packRoots"));
            Objects.requireNonNull(datapackRoot, "datapackRoot");
            Objects.requireNonNull(status, "status");
        }
    }

    public record BootstrapRequest(Path dataDirectory, Consumer<String> feedback,
                                   BukkitStartupPaths startupPaths, DataVersion dataVersion) {
        public BootstrapRequest {
            Objects.requireNonNull(dataDirectory);
            Objects.requireNonNull(feedback);
            Objects.requireNonNull(startupPaths);
            Objects.requireNonNull(dataVersion);
        }
    }

    record ProvisionOptions(
            List<PackSpec> packs,
            List<IrisGeneratorBinding> bindings,
            HttpClient client,
            Clock clock,
            Duration refreshInterval,
            Duration requestTimeout,
            int attempts,
            Duration retryDelay,
            long maxArchiveBytes,
            Path levelRoot,
            DataVersion dataVersion
    ) {
        ProvisionOptions {
            packs = List.copyOf(Objects.requireNonNull(packs, "packs"));
            bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
            Objects.requireNonNull(client, "client");
            Objects.requireNonNull(clock, "clock");
            Objects.requireNonNull(refreshInterval, "refreshInterval");
            Objects.requireNonNull(requestTimeout, "requestTimeout");
            Objects.requireNonNull(retryDelay, "retryDelay");
            Objects.requireNonNull(levelRoot, "levelRoot");
            Objects.requireNonNull(dataVersion, "dataVersion");
            if (dataVersion == DataVersion.UNSUPPORTED) {
                throw new IllegalArgumentException("Unsupported bootstrap datapack version");
            }
            if (attempts < 1 || maxArchiveBytes < 1L) {
                throw new IllegalArgumentException("Invalid bootstrap provisioning options");
            }
            Set<String> keys = new HashSet<>();
            for (PackSpec pack : packs) {
                if (!keys.add(pack.key())) {
                    throw new IllegalArgumentException("Duplicate bootstrap pack key '" + pack.key() + "'");
                }
            }
        }
    }

    record PackSpec(String key, URI source, String requiredDimension) {
        PackSpec {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(requiredDimension, "requiredDimension");
            if (!key.matches("[a-z0-9_-]+") || !requiredDimension.matches("[a-z0-9_/-]+")) {
                throw new IllegalArgumentException("Invalid bootstrap pack specification for '" + key + "'");
            }
        }
    }
}
