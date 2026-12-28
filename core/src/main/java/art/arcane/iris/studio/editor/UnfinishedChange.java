package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.editor.DurableFiles;
import art.arcane.volmlib.util.editor.StrictJson;
import art.arcane.volmlib.util.editor.service.EditorHost;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A note beside the pack that names the files of a change while they are written. A server that dies meanwhile leaves the
 * note, and the next start puts the pack back.
 */
final class UnfinishedChange {
    private static final String NOTE = ".studio-writing-";
    private static final Pattern NOTES = Pattern.compile("\\.studio-writing-([a-z0-9_-]{1,64})\\.json");
    // A note that could not be used stays under this name for the owner.
    private static final String FAILED = ".studio-failed-";
    private static final String JSON = ".json";
    private static final List<String> LEFTOVERS = List.of("." + NOTE, ".studio-review-", ".studio-ready-");

    private UnfinishedChange() {
    }

    /**
     * Before the first file is touched. From here on {@code backup} or the pack itself has to be whole. Returns the names of
     * old packs that an unfinished pack update left beside this one.
     */
    static Set<String> begin(EditorSnapshot pack, Path backup, Set<String> files) throws IOException {
        List<String> older = aside(pack, Set.of()).stream().map(folder -> folder.getFileName().toString()).toList();
        JsonObject note = new JsonObject();
        note.addProperty("backup", backup.getFileName().toString());
        note.add("files", EditorReplies.strings(List.copyOf(files)));
        note.add("older", EditorReplies.strings(older));
        DurableFiles.replace(note(pack), note.toString().getBytes(StandardCharsets.UTF_8));
        return Set.copyOf(older);
    }

    /** After the last file is written, or put back. */
    static void end(EditorSnapshot pack) {
        try {
            Files.deleteIfExists(note(pack));
        } catch (IOException failure) {
            IrisLogging.reportError("Iris Studio could not delete " + note(pack) + ". While it stays, the next start puts the pack back to its backup.", failure);
        }
    }

    /** Whether the whole old pack is in its place again, and not still beside it. */
    static boolean rolledBack(EditorSnapshot pack, Path backup, Set<String> older) throws IOException {
        return Files.isDirectory(pack.root()) && !Files.exists(backup) && aside(pack, older).isEmpty();
    }

    private static Path note(EditorSnapshot pack) {
        return pack.root().resolveSibling(NOTE + pack.key() + JSON);
    }

    // Where AtomicDirectoryPublisher keeps the old pack until it is a backup.
    private static List<Path> aside(EditorSnapshot pack, Set<String> older) throws IOException {
        return beside(pack.root().getParent(), "." + pack.key() + ".backup-").stream().filter(folder -> !older.contains(folder.getFileName().toString())).toList();
    }

    private static List<Path> beside(Path packs, String prefix) throws IOException {
        try (Stream<Path> entries = Files.list(packs)) {
            return entries.filter(entry -> entry.getFileName().toString().startsWith(prefix)).sorted().toList();
        }
    }

    /** Puts back every pack whose change did not end, and deletes the copies it worked on. Runs before the first change. */
    static void recover(Path packs, EditorHost host) throws IOException {
        if (!Files.isDirectory(packs)) {
            return;
        }
        for (Path note : beside(packs, NOTE)) {
            Matcher name = NOTES.matcher(note.getFileName().toString());
            if (!name.matches()) {
                continue;
            }
            String key = name.group(1);
            EditorSnapshot pack = new EditorSnapshot(packs.resolve(key), key);
            try {
                JsonObject change = StrictJson.object(Files.readString(note));
                if (putBack(pack, change)) {
                    host.log("Pack " + key + " is back to its backup " + change.get("backup").getAsString() + ": a change from Iris Studio did not end.");
                }
                end(pack);
            } catch (IOException | RuntimeException failure) {
                host.warn("Pack " + key + " is half written by a change from Iris Studio, and could not be put back: " + failure.getMessage() + ". " + setAside(note, FAILED + key + JSON));
            }
        }
        for (String prefix : LEFTOVERS) {
            for (Path leftover : beside(packs, prefix)) {
                AtomicDirectoryPublisher.deleteTree(leftover);
            }
        }
    }

    // A second try would write over what the owner repairs by hand.
    private static String setAside(Path note, String name) {
        try {
            Files.move(note, note.resolveSibling(name), StandardCopyOption.REPLACE_EXISTING);
            return "packs/" + name + " names the files.";
        } catch (IOException failure) {
            return "The next start tries again, because packs/" + note.getFileName() + " could not be renamed: " + failure.getMessage();
        }
    }

    /** False when the change had not touched the pack. */
    private static boolean putBack(EditorSnapshot pack, JsonObject note) throws IOException {
        Path root = pack.root();
        String name = note.get("backup").getAsString();
        Path backup = PackBackups.folder(root.getParent()).resolve(name);
        try (PackValidationRegistry.RootMutation mutation = PackValidationRegistry.beginRootMutation(root)) {
            IrisData.closeLoadedUnder(root.toFile());
            Set<String> older = names(note, "older");
            List<Path> aside = aside(pack, older);
            if (!Files.exists(backup) && aside.size() == 1) {
                Files.move(aside.getFirst(), backup);
            }
            if (rolledBack(pack, backup, older)) {
                return false;
            }
            if (!Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("packs/.backups/" + name + " is missing");
            }
            Set<String> files = names(note, "files");
            try (Stream<Path> kept = Files.walk(backup)) {
                kept.filter(Files::isRegularFile).map(backup::relativize).filter(file -> !Files.exists(root.resolve(file)))
                        .forEach(file -> files.add(file.toString()));
            }
            Files.createDirectories(root);
            Path work = Files.createTempDirectory(root.getParent(), LEFTOVERS.getLast());
            LivePackUpdate update = new LivePackUpdate(root, work, backup);
            for (String file : files) {
                update.putBack(file);
            }
            mutation.stage(PackValidator.validate(root.toFile()));
            mutation.commit();
        }
        return true;
    }

    private static Set<String> names(JsonObject note, String list) {
        Set<String> names = new TreeSet<>();
        for (JsonElement name : note.getAsJsonArray(list)) {
            names.add(name.getAsString());
        }
        return names;
    }
}
