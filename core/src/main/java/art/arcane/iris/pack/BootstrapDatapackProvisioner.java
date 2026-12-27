package art.arcane.iris.pack;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.platform.bukkit.BukkitItem;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.datapack.IrisDatapackCompiler;
import art.arcane.iris.world.lifecycle.BukkitStartupPaths;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Compiles the installed packs and the packs of existing worlds into the datapack Paper loads at startup. */
public final class BootstrapDatapackProvisioner {
    private static final String WORLD_DATAPACK_DIRECTORY = "iris";
    private static final AtomicBoolean PROVISIONED_THIS_STARTUP = new AtomicBoolean(false);
    private static final AtomicReference<String> PROVISIONED_COMPILER_INPUT_FINGERPRINT =
            new AtomicReference<>("");

    private BootstrapDatapackProvisioner() {
    }

    public static boolean wasProvisionedThisStartup() {
        return PROVISIONED_THIS_STARTUP.get();
    }

    public static String compilerInputFingerprintThisStartup() {
        return PROVISIONED_COMPILER_INPUT_FINGERPRINT.get();
    }

    public static ProvisionResult provision(BootstrapRequest request) throws IOException {
        PROVISIONED_THIS_STARTUP.set(false);
        PROVISIONED_COMPILER_INPUT_FINGERPRINT.set("");
        Path levelRoot = request.startupPaths().levelRoot();
        List<IrisGeneratorBinding> bindings = BukkitWorldConfiguration.readIrisGeneratorBindings(
                request.startupPaths().worldGenerators(),
                levelId(levelRoot),
                levelRoot
        );
        Path normalizedData = request.dataDirectory().toAbsolutePath().normalize();
        Path bootstrapRoot = normalizedData.resolve("bootstrap");
        Path datapacksRoot = levelRoot.toAbsolutePath().normalize().resolve("datapacks");
        Path datapackRoot = datapacksRoot.resolve(WORLD_DATAPACK_DIRECTORY);
        Path markerFile = bootstrapRoot.resolve("provisioned.properties");
        Files.createDirectories(normalizedData.resolve("packs"));
        Files.createDirectories(bootstrapRoot);
        Files.createDirectories(datapacksRoot);

        Properties previousMarker = Files.isRegularFile(markerFile) ? loadProperties(markerFile) : new Properties();
        boolean existingDatapack = isDatapackRoot(datapackRoot, false);
        Path compileContainer = null;
        Path datapackBackup = null;
        boolean datapackReplaced = false;
        boolean committed = false;
        try {
            List<File> packRoots = IrisDatapackCompiler.collectPackRoots(normalizedData, levelRoot);
            IDataFixer fixer = request.dataVersion().get();
            if (fixer == null) {
                throw new IOException("Selected Iris datapack fixer is unavailable during bootstrap");
            }
            String compilerIdentity = IrisDatapackCompiler.compilerIdentity(fixer);
            String aggregateFingerprint = packRootsFingerprint(packRoots);
            String compilerInputFingerprint = IrisDatapackCompiler.computeInputFingerprint(
                    packRoots, bindings, fixer, false);
            boolean rebuildDatapack = !existingDatapack
                    || !aggregateFingerprint.equals(previousMarker.getProperty("aggregateFingerprint"))
                    || !compilerInputFingerprint.equals(previousMarker.getProperty("compilerInputFingerprint"))
                    || !compilerIdentity.equals(previousMarker.getProperty("compilerIdentity"))
                    || !datapackRoot.toString().equals(previousMarker.getProperty("datapackPath"))
                    || !directoryFingerprint(datapackRoot).equals(previousMarker.getProperty("datapackFingerprint"));
            if (rebuildDatapack) {
                compileContainer = datapacksRoot.resolve("." + WORLD_DATAPACK_DIRECTORY + "-stage-" + UUID.randomUUID());
                Files.createDirectories(compileContainer);
                KList<File> outputFolders = new KList<File>().qadd(compileContainer.toFile());
                IrisDatapackCompiler.compile(packRoots, outputFolders, bindings, fixer, false, BukkitItem::isInGame);
                if (!isDatapackRoot(compileContainer, !packRoots.isEmpty())) {
                    throw new IOException("Canonical Iris datapack compiler produced incomplete output at " + compileContainer);
                }
                datapackBackup = replaceWithBackup(compileContainer, datapackRoot);
                compileContainer = null;
                datapackReplaced = true;
            }

            List<File> finalPackRoots = IrisDatapackCompiler.collectPackRoots(normalizedData, levelRoot);
            if (!isDatapackRoot(datapackRoot, !finalPackRoots.isEmpty())) {
                throw new IOException("Bootstrap datapack output is incomplete at " + datapackRoot);
            }
            String finalCompilerInputFingerprint = IrisDatapackCompiler.computeInputFingerprint(
                    finalPackRoots, bindings, fixer, false);
            Properties marker = new Properties();
            marker.setProperty("aggregateFingerprint", packRootsFingerprint(finalPackRoots));
            marker.setProperty("compilerIdentity", compilerIdentity);
            marker.setProperty("compilerInputFingerprint", finalCompilerInputFingerprint);
            marker.setProperty("datapackFingerprint", directoryFingerprint(datapackRoot));
            marker.setProperty("datapackPath", datapackRoot.toString());
            storePropertiesAtomic(markerFile, marker);
            committed = true;
            PROVISIONED_COMPILER_INPUT_FINGERPRINT.set(finalCompilerInputFingerprint);
            PROVISIONED_THIS_STARTUP.set(true);
            deleteQuietly(datapackBackup, request.feedback());

            ProvisionStatus status;
            if (!existingDatapack) {
                status = ProvisionStatus.INSTALLED;
            } else if (rebuildDatapack) {
                status = ProvisionStatus.UPDATED;
            } else {
                status = ProvisionStatus.UNCHANGED;
            }
            return new ProvisionResult(datapackRoot, status);
        } catch (IOException | RuntimeException | LinkageError failure) {
            if (!committed && datapackReplaced) {
                try {
                    restore(datapackRoot, datapackBackup);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            if (failure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            throw new IOException("Iris bootstrap provisioning failed", failure);
        } finally {
            deleteQuietly(compileContainer, request.feedback());
        }
    }

    private static boolean isDatapackRoot(Path path, boolean requiresGeneratedTypes) {
        return Files.isRegularFile(path.resolve("pack.mcmeta"))
                && (!requiresGeneratedTypes || Files.isDirectory(path.resolve("data/iris/dimension_type")));
    }

    private static String packRootsFingerprint(List<File> packRoots) throws IOException {
        MessageDigest digest = digest();
        List<Path> roots = packRoots.stream()
                .map(File::toPath)
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .sorted(Comparator.comparing(Path::toString))
                .toList();
        for (Path root : roots) {
            digest.update(root.toString().getBytes(StandardCharsets.UTF_8));
            digest.update(directoryFingerprint(root).getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String directoryFingerprint(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return "";
        }
        Path scanRoot = root.toRealPath();
        MessageDigest digest = digest();
        try (Stream<Path> stream = Files.walk(scanRoot)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> scanRoot.relativize(path).toString()))
                    .toList();
            byte[] buffer = new byte[8192];
            for (Path file : files) {
                String relative = scanRoot.relativize(file).toString().replace('\\', '/');
                digest.update(relative.getBytes(StandardCharsets.UTF_8));
                try (InputStream input = Files.newInputStream(file)) {
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        digest.update(buffer, 0, read);
                    }
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static Path replaceWithBackup(Path staged, Path target) throws IOException {
        Path backup = target.resolveSibling("." + target.getFileName() + "-backup-" + UUID.randomUUID());
        if (Files.exists(target)) {
            move(target, backup, false);
        } else {
            backup = null;
        }
        try {
            move(staged, target, false);
            return backup;
        } catch (IOException failure) {
            if (backup != null && Files.exists(backup)) {
                move(backup, target, false);
            }
            throw failure;
        }
    }

    private static void restore(Path target, Path backup) throws IOException {
        delete(target);
        if (backup != null && Files.exists(backup)) {
            move(backup, target, false);
        }
    }

    private static void move(Path source, Path target, boolean replace) throws IOException {
        Files.createDirectories(target.getParent());
        try {
            if (replace) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (AtomicMoveNotSupportedException exception) {
            if (replace) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
        }
    }

    private static void delete(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> entries = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path entry : entries) {
                Files.deleteIfExists(entry);
            }
        }
    }

    private static String levelId(Path levelRoot) throws IOException {
        Path fileName = Objects.requireNonNull(levelRoot, "levelRoot").getFileName();
        if (fileName == null || fileName.toString().isBlank()) {
            throw new IOException("Configured level root has no Paper startup level id: " + levelRoot);
        }
        return fileName.toString();
    }

    private static void deleteQuietly(Path path, Consumer<String> feedback) {
        try {
            delete(path);
        } catch (IOException exception) {
            feedback.accept("Unable to clean temporary Iris bootstrap path " + path + ": " + exception.getMessage());
        }
    }

    private static Properties loadProperties(Path path) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
        }
        return properties;
    }

    private static void storePropertiesAtomic(Path path, Properties properties) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.store(output, null);
            }
            move(temporary, path, true);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public enum ProvisionStatus {
        INSTALLED,
        UPDATED,
        UNCHANGED
    }

    public record ProvisionResult(Path datapackRoot, ProvisionStatus status) {
        public ProvisionResult {
            Objects.requireNonNull(datapackRoot, "datapackRoot");
            Objects.requireNonNull(status, "status");
        }
    }

    public record BootstrapRequest(Path dataDirectory, Consumer<String> feedback,
                                   BukkitStartupPaths startupPaths, DataVersion dataVersion) {
        public BootstrapRequest {
            Objects.requireNonNull(dataDirectory, "dataDirectory");
            Objects.requireNonNull(feedback, "feedback");
            Objects.requireNonNull(startupPaths, "startupPaths");
            Objects.requireNonNull(dataVersion, "dataVersion");
            if (dataVersion == DataVersion.UNSUPPORTED) {
                throw new IllegalArgumentException("Unsupported bootstrap datapack version");
            }
        }
    }
}
