package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.world.history.GenerationHistory;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds the packs a server compiles: installed packs, the pack history of the main world, and the pack
 * histories of every dimension world, each once by real path.
 */
final class CompilerPackRoots {
    private static final int WORLD_PACK_SCAN_DEPTH = 8;

    private CompilerPackRoots() {
    }

    static List<File> collect(Path dataDirectory, Path serverRoot, boolean validateWholePack) throws IOException {
        LinkedHashMap<Path, File> roots = new LinkedHashMap<>();
        collectInstalledPackRoots(dataDirectory.resolve("packs"), roots, validateWholePack);
        collectCanonicalWorldPackRoot(serverRoot, roots, validateWholePack);
        collectWorldPackRoots(serverRoot.resolve("dimensions"), roots, validateWholePack);
        return new ArrayList<>(roots.values());
    }

    /** Whether the folder has at least one dimension definition, reached without following links. */
    static boolean hasDimensions(Path root) {
        Path dimensions = root.resolve("dimensions");
        if (Files.isSymbolicLink(dimensions)
                || !Files.isDirectory(dimensions, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try (Stream<Path> stream = Files.walk(dimensions)) {
            return stream.anyMatch(path -> !Files.isSymbolicLink(path)
                    && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    && path.getFileName().toString().endsWith(".json"));
        } catch (IOException e) {
            return false;
        }
    }

    private static void collectInstalledPackRoots(
            Path packsRoot,
            Map<Path, File> roots,
            boolean validateWholePack
    ) throws IOException {
        List<File> candidates = PackDirectoryResolver.listVisiblePackDirectoriesOrThrow(packsRoot.toFile());
        for (File candidate : candidates) {
            addPackRoot(candidate.toPath(), roots, validateWholePack);
        }
    }

    private static void collectWorldPackRoots(
            Path dimensionsRoot,
            Map<Path, File> roots,
            boolean validateWholePack
    ) throws IOException {
        if (Files.isSymbolicLink(dimensionsRoot)
                || !Files.isDirectory(dimensionsRoot, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        List<Path> namespaces = visibleDirectories(dimensionsRoot);
        List<Path> candidates = new ArrayList<>();
        for (Path namespace : namespaces) {
            collectNamespaceWorldPackRoots(namespace, candidates);
        }
        candidates.sort(Comparator.comparing(Path::toString));
        for (Path candidate : candidates) {
            addPackRoot(candidate, roots, validateWholePack);
        }
    }

    private static void collectCanonicalWorldPackRoot(
            Path worldRoot,
            Map<Path, File> roots,
            boolean validateWholePack
    ) throws IOException {
        if (Files.isSymbolicLink(worldRoot)
                || !Files.isDirectory(worldRoot, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        List<Path> candidates = new ArrayList<>();
        collectWorldRootPackRoots(worldRoot, candidates);
        candidates.sort(Comparator.comparing(Path::toString));
        for (Path candidate : candidates) {
            addPackRoot(candidate, roots, validateWholePack);
        }
    }

    private static void collectNamespaceWorldPackRoots(
            Path namespace,
            List<Path> candidates
    ) throws IOException {
        Files.walkFileTree(namespace, Set.of(), WORLD_PACK_SCAN_DEPTH, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(
                    Path directory,
                    BasicFileAttributes attributes
            ) throws IOException {
                if (!directory.equals(namespace)
                        && PackDirectoryResolver.isHiddenName(directory.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                if (collectWorldRootPackRoots(directory, candidates)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static boolean collectWorldRootPackRoots(
            Path worldRoot,
            List<Path> candidates
    ) throws IOException {
        Path irisRoot = worldRoot.resolve("iris");
        Path generationRoot = irisRoot.resolve("generation");
        if (!Files.isSymbolicLink(irisRoot)
                && (Files.exists(generationRoot, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(generationRoot))) {
            GenerationHistory.PackInspection history = GenerationHistory.inspectPacks(worldRoot);
            candidates.add(history.activePackRoot());
            history.pendingPackRoot().ifPresent(candidates::add);
            return true;
        }
        Path legacyPack = irisRoot.resolve("pack");
        if (!Files.isSymbolicLink(irisRoot)
                && !Files.isSymbolicLink(legacyPack)
                && Files.isDirectory(legacyPack, LinkOption.NOFOLLOW_LINKS)
                && hasDimensions(legacyPack)) {
            candidates.add(legacyPack);
            return true;
        }
        return false;
    }

    private static List<Path> visibleDirectories(Path root) throws IOException {
        try (Stream<Path> entries = Files.list(root)) {
            return entries
                    .filter(entry -> !PackDirectoryResolver.isHiddenName(entry.getFileName().toString()))
                    .filter(entry -> !Files.isSymbolicLink(entry))
                    .filter(entry -> Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
        }
    }

    private static void addPackRoot(
            Path root,
            Map<Path, File> roots,
            boolean validateWholePack
    ) throws IOException {
        if (!hasDimensions(root)) {
            return;
        }
        Path normalized = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            return;
        }
        Path identity = normalized.toRealPath();
        if (!Files.isDirectory(identity, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (validateWholePack) {
            PackDirectoryResolver.requireSafePackTree(normalized.toFile());
        }
        roots.putIfAbsent(identity, normalized.toFile());
    }
}
