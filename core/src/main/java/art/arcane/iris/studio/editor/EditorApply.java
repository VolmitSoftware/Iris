package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.volmlib.util.editor.StrictJson;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Writes a reviewed change set to an authoring pack that no running world reads. A studio world on the pack hotloads
 * the new files.
 */
final class EditorApply {
    static final EditorError.Code PACK_ACTIVE = new EditorError.Code("pack-active", 409);
    static final EditorError.Code CONFLICT = new EditorError.Code("conflict", 409);
    static final EditorError.Code INVALID_PACK = new EditorError.Code("invalid-pack", 422);
    private static final Duration RELOAD_LIMIT = Duration.ofSeconds(60);
    private static final int MAX_PROBLEMS = 20;
    private static final int MAX_PROBLEM = 500;

    private EditorApply() {
    }

    /** What the pairing behind the change may still do. */
    interface Authority {
        /** Refuses when the pairing ended or may not write this pack any more. */
        void check() throws EditorError;

        /** Whether it may write files that run console commands. */
        boolean commands();
    }

    /** Where new contents come from. */
    @FunctionalInterface
    interface Contents {
        Optional<Path> find(String sha256);
    }

    /** {@code files} maps each path to the hash of its new content, or to nothing when it is deleted. */
    record Change(EditorSnapshot pack, String revision, Map<String, Optional<String>> files) {
    }

    /** {@code hotload} is null when no studio world has the pack open, else why one could not take the files over. */
    record Applied(PackManifest pack, String backup, JsonArray hotload) {
    }

    private record Stamp(FileTime modified, long size, Object key) {
    }

    static Applied apply(Change change, Contents uploads, OpenStudios studios, Authority authority, Consumer<EditorChanges.State> step) throws EditorError, IOException {
        EditorSnapshot source = change.pack();
        Path root = source.root();
        PackManifest expected;
        Path backup;
        List<OpenStudios.Studio> readers;
        try (LifecycleOperationCoordinator.Lease lease = LifecycleOperationCoordinator.get().acquire(
                LifecycleOperationCoordinator.Domain.PACK_MUTATION, LifecycleOperationCoordinator.OperationKind.PACK_PUBLISH, source.key())) {
            step.accept(EditorChanges.State.CHECKING);
            idle(source, authority);
            Map<Path, Stamp> initial = inspect(root);
            PackManifest current = PackReader.fresh(source);
            if (!change.revision().equals(current.revision())) {
                throw conflict(current);
            }
            Map<String, Path> contents = contents(change, current, uploads);
            Path temp = Files.createTempDirectory(root.getParent(), ".studio-review-");
            Path prepared = root.resolveSibling(".studio-ready-" + UUID.randomUUID());
            try {
                Path candidate = Files.createDirectory(temp.resolve(source.key()));
                expected = stage(change, current, contents, candidate);
                PackValidationResult result = PackValidator.validate(candidate.toFile());
                if (!result.isLoadable()) {
                    throw invalid(result.getBlockingErrors());
                }
                load(change, candidate);
                List<String> commands = authority.commands() ? List.of() : EditorCommandFiles.among(candidate, contents.keySet());
                if (!commands.isEmpty()) {
                    throw commandsRefused(commands);
                }
                Files.move(candidate, prepared);
                backup = PackBackups.next(source);
                if (!initial.equals(inspect(root))) {
                    throw conflict(PackReader.fresh(source));
                }
                PackManifest again = PackReader.fresh(source);
                if (!again.equals(current)) {
                    throw conflict(again);
                }
                idle(source, authority);
                step.accept(EditorChanges.State.WRITING);
                readers = readers(root, studios);
                if (readers.isEmpty()) {
                    publish(change, prepared, backup, result, expected, initial, studios, authority);
                } else {
                    overwrite(change, prepared, backup, result, expected, initial, authority);
                }
                UnfinishedChange.end(source);
                PackBackups.prune(source, backup);
            } finally {
                AtomicDirectoryPublisher.deleteTree(temp);
                AtomicDirectoryPublisher.deleteTree(prepared);
            }
        } catch (LifecycleOperationCoordinator.BusyException busy) {
            throw new EditorError(EditorError.Code.BUSY, busy.getMessage());
        }
        JsonArray hotload = null;
        if (!readers.isEmpty()) {
            step.accept(EditorChanges.State.RELOADING);
            hotload = StudioReload.run(readers, RELOAD_LIMIT);
        }
        return new Applied(expected, backup.getFileName().toString(), hotload);
    }

    // Includes metadata that is deliberately not sent to the client, and hidden files.
    private static Map<Path, Stamp> inspect(Path root) throws IOException {
        Map<Path, Stamp> stamps = new HashMap<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attributes.isDirectory() && !attributes.isRegularFile()) {
                    throw new IOException("The pack holds a link or a special file: " + path);
                }
                stamps.put(root.relativize(path), new Stamp(attributes.lastModifiedTime(), attributes.size(), attributes.fileKey()));
            }
        }
        return stamps;
    }

    /** The new content of every written file: an upload, or a file of the pack that has it already. */
    private static Map<String, Path> contents(Change change, PackManifest current, Contents uploads) throws EditorError {
        Map<String, String> present = new HashMap<>();
        current.files().forEach((path, entry) -> present.put(entry.sha256(), path));
        Map<String, Path> contents = new TreeMap<>();
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, Optional<String>> file : change.files().entrySet()) {
            if (file.getValue().isEmpty()) {
                if (!current.files().containsKey(file.getKey())) {
                    throw new EditorError(EditorError.Code.INVALID_REQUEST, "The pack has no " + file.getKey() + ".");
                }
                continue;
            }
            String sha256 = file.getValue().get();
            Optional<Path> content = uploads.find(sha256);
            if (content.isEmpty() && present.containsKey(sha256)) {
                content = Optional.of(change.pack().root().resolve(present.get(sha256)));
            }
            content.ifPresentOrElse(found -> contents.put(file.getKey(), found), () -> missing.add(sha256));
        }
        if (!missing.isEmpty()) {
            throw refused(EditorError.Code.INVALID_REQUEST, "Some contents were not uploaded.", "missing", missing.stream().distinct().toList());
        }
        return contents;
    }

    static void copy(Path root, Path stage) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path file : (Iterable<Path>) paths::iterator) {
                if (file.equals(root)) {
                    continue;
                }
                if (!Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("The pack holds a link or a special file: " + file);
                }
                Files.copy(file, stage.resolve(root.relativize(file)), LinkOption.NOFOLLOW_LINKS, StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
    }

    /** Writes the pack as it will be into {@code stage} and says what it holds then. */
    private static PackManifest stage(Change change, PackManifest current, Map<String, Path> contents, Path stage) throws EditorError, IOException {
        copy(change.pack().root(), stage);
        Map<String, Optional<PackManifest.Entry>> changes = new HashMap<>();
        for (Map.Entry<String, Optional<String>> file : change.files().entrySet()) {
            Path target = stage.resolve(file.getKey());
            Path content = contents.get(file.getKey());
            if (content == null) {
                Files.delete(target);
                changes.put(file.getKey(), Optional.empty());
                continue;
            }
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
            if (EditorSnapshot.ends(file.getKey(), ".json")) {
                strict(file.getKey(), target);
            }
            changes.put(file.getKey(), Optional.of(new PackManifest.Entry(file.getValue().get(), Files.size(target))));
        }
        PackManifest expected = current.with(changes);
        if (expected.equals(current)) {
            throw new EditorError(EditorError.Code.INVALID_REQUEST, "The pack has these files already.");
        }
        if (!expected.equals(PackReader.fresh(new EditorSnapshot(stage, change.pack().key())))) {
            throw conflict(PackReader.fresh(change.pack()));
        }
        return expected;
    }

    private static void strict(String name, Path file) throws EditorError, IOException {
        String text = Files.readString(file);
        try {
            StrictJson.object(text);
        } catch (IOException malformed) {
            throw invalid(List.of(name + ": " + malformed.getMessage()));
        }
    }

    private static void load(Change change, Path candidate) throws EditorError {
        IrisData loader = IrisData.openRuntime(candidate.toFile());
        try {
            List<String> problems = new ArrayList<>();
            if (loader.getDimensionLoader().load(change.pack().key()) == null) {
                problems.add(change.pack().dimension() + ": does not load");
            }
            change.files().forEach((path, content) -> {
                if (content.isEmpty()) {
                    return;
                }
                String name = path.substring(path.indexOf('/') + 1, path.lastIndexOf('.'));
                if (EditorSnapshot.ends(path, ".iob") && loader.getObjectLoader().load(name) == null
                        || EditorSnapshot.ends(path, ".png") && loader.getImageLoader().load(name) == null) {
                    problems.add(path + ": does not load");
                }
            });
            if (!problems.isEmpty()) {
                throw invalid(problems);
            }
        } finally {
            loader.close();
        }
    }

    private static void idle(EditorSnapshot source, Authority authority) throws EditorError {
        authority.check();
        if (IrisData.hasActiveEngines(source.root().toFile())) {
            throw new EditorError(PACK_ACTIVE, "A running world uses this pack.");
        }
    }

    // A studio world runs on a copy of its pack, so it is not one of the active engines of the root.
    private static List<OpenStudios.Studio> readers(Path root, OpenStudios studios) throws IOException {
        List<OpenStudios.Studio> readers = new ArrayList<>();
        for (OpenStudios.Studio studio : studios.list()) {
            if (Files.exists(studio.pack()) && Files.isSameFile(root, studio.pack())) {
                readers.add(studio);
            }
        }
        return readers;
    }

    private static void publish(Change change, Path stage, Path backup, PackValidationResult result, PackManifest expected,
                                Map<Path, Stamp> initial, OpenStudios studios, Authority authority) throws EditorError, IOException {
        EditorSnapshot source = change.pack();
        Path root = source.root();
        PackValidationResult previous = PackValidationRegistry.get(root);
        Set<String> older = UnfinishedChange.begin(source, backup, change.files().keySet());
        try (PackValidationRegistry.RootMutation mutation = PackValidationRegistry.beginRootMutation(root)) {
            IrisData.closeLoadedUnder(root.toFile());
            try (AtomicDirectoryPublisher.Publication publication = AtomicDirectoryPublisher.publish(stage, root)) {
                if (!publication.retainBackup(backup) || !initial.equals(inspect(backup))) {
                    throw conflict(PackReader.fresh(new EditorSnapshot(backup, source.key())));
                }
                IrisData active = IrisData.get(root.toFile());
                if (active.getDimensionLoader().load(source.key()) == null || !expected.equals(PackReader.fresh(source))) {
                    throw new IOException("The written pack differs from the checked one");
                }
                idle(source, authority);
                if (!readers(root, studios).isEmpty()) {
                    throw new EditorError(EditorError.Code.BUSY, "A studio world opened this pack.");
                }
                mutation.stage(result);
                mutation.commit();
                publication.commit();
                PackValidationRegistry.publish(result);
            }
        } catch (EditorError | IOException | RuntimeException | Error failure) {
            IrisData.closeLoadedUnder(root.toFile());
            if (UnfinishedChange.rolledBack(source, backup, older)) {
                UnfinishedChange.end(source);
            }
            if (previous != null) {
                PackValidationRegistry.publish(root, previous);
            }
            throw failure;
        }
    }

    private static void overwrite(Change change, Path stage, Path backup, PackValidationResult result, PackManifest expected,
                                  Map<Path, Stamp> initial, Authority authority) throws EditorError, IOException {
        EditorSnapshot source = change.pack();
        Path root = source.root();
        PackValidationResult previous = PackValidationRegistry.get(root);
        boolean intact = true;
        try (PackValidationRegistry.RootMutation mutation = PackValidationRegistry.beginRootMutation(root)) {
            LivePackUpdate update = new LivePackUpdate(root, stage, backup);
            try {
                update.backUp();
                idle(source, authority);
                if (!initial.equals(inspect(root))) {
                    throw conflict(PackReader.fresh(source));
                }
                UnfinishedChange.begin(source, backup, change.files().keySet());
                for (Map.Entry<String, Optional<String>> file : change.files().entrySet()) {
                    if (file.getValue().isEmpty()) {
                        update.delete(file.getKey());
                    } else {
                        update.replace(file.getKey());
                    }
                }
                if (!expected.equals(PackReader.fresh(source))) {
                    throw new IOException("The written pack differs from the checked one");
                }
                mutation.stage(result);
                mutation.commit();
                PackValidationRegistry.publish(result);
                IrisData.invalidateLoadedAuthoringResources(root.toFile());
            } catch (EditorError | IOException | RuntimeException | Error failure) {
                intact = update.restore();
                if (intact) {
                    UnfinishedChange.end(source);
                    update.discard();
                }
                IrisData.invalidateLoadedAuthoringResources(root.toFile());
                throw failure;
            }
        } catch (EditorError | IOException | RuntimeException | Error failure) {
            if (intact && previous != null) {
                PackValidationRegistry.publish(root, previous);
            }
            throw failure;
        }
    }

    private static EditorError conflict(PackManifest present) {
        JsonObject extra = new JsonObject();
        extra.addProperty("revision", present.revision());
        return new EditorError(CONFLICT, "The pack changed on the server.", -1, extra);
    }

    private static EditorError invalid(List<String> problems) {
        return refused(INVALID_PACK, "The pack does not load.", "problems", problems.stream().limit(MAX_PROBLEMS)
                .map(problem -> problem.length() > MAX_PROBLEM ? problem.substring(0, MAX_PROBLEM - 3) + "..." : problem).toList());
    }

    private static EditorError commandsRefused(List<String> files) {
        JsonObject extra = new JsonObject();
        extra.addProperty("scope", IrisEditorScope.APPLY_COMMANDS.wireName());
        extra.add("files", EditorReplies.strings(files));
        return new EditorError(EditorError.Code.SCOPE_MISSING, "These files run console commands.", -1, extra);
    }

    private static EditorError refused(EditorError.Code code, String message, String field, List<String> values) {
        JsonObject extra = new JsonObject();
        extra.add(field, EditorReplies.strings(values));
        return new EditorError(code, message, -1, extra);
    }
}
