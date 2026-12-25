package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.volmlib.util.editor.StrictJson;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Writes a reviewed change set to an authoring pack that no running world reads. A studio world on the pack hotloads
 * the new files.
 */
final class EditorApply {
    // Studio gives up on an answer after 100 seconds, and the checks before the reload need a part of that.
    private static final Duration RELOAD_LIMIT = Duration.ofSeconds(60);

    private EditorApply() {}

    static final class Invalid extends IOException {}
    static final class Active extends IOException {}

    private record Stamp(FileTime modified, long size, Object key) {}

    // Include metadata that is deliberately not sent to the client, including hidden files.
    private static Map<Path, Stamp> inspect(Path root) throws IOException {
        var result = new HashMap<Path, Stamp>();
        try (var paths = Files.walk(root)) {
            for (var it = paths.iterator(); it.hasNext();) {
                var path = it.next();
                var attr = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attr.isDirectory() && !attr.isRegularFile()) throw new IOException("Unsupported entry");
                result.put(root.relativize(path), new Stamp(attr.lastModifiedTime(), attr.size(), attr.fileKey()));
            }
        }
        return result;
    }

    static void copy(Path root, Path stage) throws IOException {
        try (var paths = Files.walk(root)) {
            for (var it = paths.iterator(); it.hasNext();) {
                var file = it.next();
                if (file.equals(root)) continue;
                if (!Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS) &&
                        !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe entry");
                Files.copy(file, stage.resolve(root.relativize(file)), LinkOption.NOFOLLOW_LINKS,
                        StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
    }

    static void stage(EditorSnapshot source, Path stage, JsonObject files) throws IOException {
        if (files.isEmpty()) throw new Invalid();
        var root = source.root();
        copy(root, stage);
        for (var edit : files.entrySet()) {
            var name = edit.getKey();
            if (name.length() > 512 || !name.matches("[a-z0-9_-]+/(?:[a-z0-9_-]+/)*[a-z0-9_-]+[.](json|iob|png)")
                    || !source.include(root.resolve(name))
                    || name.startsWith("dimensions/") && !name.equals("dimensions/" + source.key() + ".json")) {
                throw new Invalid();
            }
            var target = stage.resolve(name);
            if (edit.getValue().isJsonNull()) {
                if (name.startsWith("dimensions/") || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                    throw new Invalid();
                }
                Files.delete(target);
                continue;
            }
            if (!(edit.getValue() instanceof JsonPrimitive value) || !value.isString()) throw new Invalid();
            byte[] data;
            try {
                data = Base64.getDecoder().decode(value.getAsString());
                if (name.endsWith(".json")) StrictJson.object(new String(data, StandardCharsets.UTF_8));
            } catch (IOException | IllegalArgumentException bad) {
                throw new Invalid();
            }
            Files.createDirectories(target.getParent());
            Files.write(target, data, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS);
        }
    }

    static String revision(EditorSnapshot source) throws IOException {
        return source.read().get("revision").getAsString();
    }

    private static void idle(EditorSnapshot source, BooleanSupplier authorized) throws IOException {
        if (!authorized.getAsBoolean() || IrisData.hasActiveEngines(source.root().toFile())) throw new Active();
    }

    // A studio world runs on a copy of its pack, so it is not one of the active engines of the root.
    private static List<OpenStudios.Studio> readers(Path root, OpenStudios studios) throws IOException {
        List<OpenStudios.Studio> readers = new ArrayList<>();
        for (OpenStudios.Studio studio : studios.list()) {
            if (Files.exists(studio.pack()) && Files.isSameFile(root, studio.pack())) readers.add(studio);
        }
        return readers;
    }

    static JsonObject apply(EditorSnapshot source, JsonObject request, OpenStudios studios,
                            BooleanSupplier authorized) throws IOException {
        if (!request.keySet().equals(Set.of("revision", "files"))
                || !(request.get("files") instanceof JsonObject changes)
                || !(request.get("revision") instanceof JsonPrimitive rev) || !rev.isString()) throw new Invalid();
        var root = source.root();
        var answer = new JsonObject();
        List<OpenStudios.Studio> readers;
        try (var lease = LifecycleOperationCoordinator.get().acquire(
                LifecycleOperationCoordinator.Domain.PACK_MUTATION,
                LifecycleOperationCoordinator.OperationKind.PACK_PUBLISH, source.key())) {
            idle(source, authorized);
            var initial = inspect(root);
            if (!rev.getAsString().equals(revision(source))) throw new IOException("Stale revision");
            Path temp = Files.createTempDirectory(root.getParent(), ".studio-review-");
            Path prepared = root.resolveSibling(".studio-ready-" + UUID.randomUUID());
            try {
                Path candidate = Files.createDirectory(temp.resolve(source.key()));
                stage(source, candidate, changes);
                var staged = new EditorSnapshot(candidate, source.key());
                var expected = revision(staged);
                if (expected.equals(rev.getAsString())) throw new Invalid();
                var result = PackValidator.validate(candidate.toFile());
                if (!result.isLoadable()) throw new Invalid();
                var loader = IrisData.openRuntime(candidate.toFile());
                try {
                    if (loader.getDimensionLoader().load(source.key()) == null) throw new Invalid();
                    for (var change : changes.entrySet()) {
                        if (change.getValue().isJsonNull()) continue;
                        var path = change.getKey();
                        if (path.endsWith(".iob") && loader.getObjectLoader().load(
                                path.substring("objects/".length(), path.length() - 4)) == null) throw new Invalid();
                        if (path.endsWith(".png") && loader.getImageLoader().load(
                                path.substring("images/".length(), path.length() - 4)) == null) throw new Invalid();
                    }
                } finally {
                    loader.close();
                }
                Files.move(candidate, prepared);
                var backups = root.resolveSibling(".backups");
                if (Files.isSymbolicLink(backups)) throw new IOException("Unsafe backup root");
                Files.createDirectories(backups);
                var backup = backups.resolve(source.key() + "-" + UUID.randomUUID());
                if (!initial.equals(inspect(root)) || !rev.getAsString().equals(revision(source))) {
                    throw new IOException("Pack changed during review");
                }
                idle(source, authorized);
                readers = readers(root, studios);
                if (readers.isEmpty()) {
                    publish(source, prepared, backup, result, expected, initial, studios, authorized);
                } else {
                    overwrite(source, prepared, backup, result, expected, initial, changes, authorized);
                }
                answer.addProperty("revision", expected);
                answer.addProperty("backup", backup.getFileName().toString());
                answer.addProperty("pack", source.key());
            } finally {
                AtomicDirectoryPublisher.deleteTree(temp);
                AtomicDirectoryPublisher.deleteTree(prepared);
            }
        }
        if (!readers.isEmpty()) answer.add("hotload", StudioReload.run(readers, RELOAD_LIMIT));
        return answer;
    }

    private static void publish(EditorSnapshot source, Path stage, Path backup, PackValidationResult result,
                                String expected, Map<Path, Stamp> initial, OpenStudios studios,
                                BooleanSupplier authorized) throws IOException {
        var root = source.root();
        var previous = PackValidationRegistry.get(root);
        var guard = PackValidationRegistry.beginRootMutation(root);
        try (var mutation = guard) {
            IrisData.closeLoadedUnder(root.toFile());
            try (var publication = AtomicDirectoryPublisher.publish(stage, root)) {
                if (!publication.retainBackup(backup) || !initial.equals(inspect(backup))) {
                    throw new IOException("Source changed while creating backup");
                }
                var active = IrisData.get(root.toFile());
                if (active.getDimensionLoader().load(source.key()) == null || !expected.equals(revision(source))) {
                    throw new IOException("Activation mismatch");
                }
                idle(source, authorized);
                if (!readers(root, studios).isEmpty()) throw new Active();
                mutation.stage(result);
                mutation.commit();
                publication.commit();
                PackValidationRegistry.publish(result);
            }
        } catch (IOException | RuntimeException failure) {
            IrisData.closeLoadedUnder(root.toFile());
            if (previous != null) PackValidationRegistry.publish(root, previous);
            throw failure;
        }
    }

    private static void overwrite(EditorSnapshot source, Path stage, Path backup, PackValidationResult result,
                                  String expected, Map<Path, Stamp> initial, JsonObject changes,
                                  BooleanSupplier authorized) throws IOException {
        Path root = source.root();
        PackValidationResult previous = PackValidationRegistry.get(root);
        boolean intact = true;
        try (PackValidationRegistry.RootMutation mutation = PackValidationRegistry.beginRootMutation(root)) {
            LivePackUpdate update = new LivePackUpdate(root, stage, backup);
            try {
                update.backUp();
                idle(source, authorized);
                if (!initial.equals(inspect(root))) throw new IOException("Source changed while creating backup");
                for (String name : changes.keySet()) {
                    if (changes.get(name).isJsonNull()) update.delete(name);
                    else update.replace(name);
                }
                if (!expected.equals(revision(source))) throw new IOException("Activation mismatch");
                mutation.stage(result);
                mutation.commit();
                PackValidationRegistry.publish(result);
                IrisData.invalidateLoadedAuthoringResources(root.toFile());
            } catch (IOException | RuntimeException failure) {
                intact = update.restore();
                IrisData.invalidateLoadedAuthoringResources(root.toFile());
                throw failure;
            }
        } catch (IOException | RuntimeException failure) {
            if (intact && previous != null) PackValidationRegistry.publish(root, previous);
            throw failure;
        }
    }
}
