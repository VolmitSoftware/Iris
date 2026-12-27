package art.arcane.iris.pack.loading;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The snippet files of one pack. Hundreds of recipes name the same few rooms and themes, so a file is looked up once
 * and its parsed form is shared while the pack loads. Nobody may change a parsed snippet.
 */
final class SnippetFiles {
    /** A longer file is a drawing one or two recipes use, and parsed it takes many times the memory of its text. */
    private static final int LONGEST_KEPT = 16 * 1_024;
    private static final Duration KEPT_UNUSED = Duration.ofMinutes(1);

    private final File packFolder;
    private volatile Kept kept = Kept.nothing();

    SnippetFiles(File packFolder) {
        this.packFolder = packFolder;
    }

    SnippetFolder.Lookup find(String snippetType, String reference) {
        SnippetFolder folder = new SnippetFolder(snippetType);
        return kept.lookups().computeIfAbsent(folder.keyOf(reference), key -> folder.find(packFolder, key));
    }

    JsonElement read(File file) throws IOException {
        Cache<File, JsonElement> parsed = kept.parsed();
        JsonElement known = parsed.getIfPresent(file);
        if (known != null) {
            return known;
        }
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        JsonElement snippet = parse(text);
        if (text.length() <= LONGEST_KEPT) {
            parsed.put(file, snippet);
        }
        return snippet;
    }

    /** The next use of a snippet reads its file again. A read that is under way cannot bring the old text back. */
    void forget() {
        kept = Kept.nothing();
    }

    private static JsonElement parse(String text) {
        JsonReader reader = new JsonReader(new StringReader(text));
        // Minecraft 1.21.1 ships Gson 2.10.1, which predates Strictness.
        reader.setLenient(true);
        return JsonParser.parseReader(reader);
    }

    private record Kept(Map<String, SnippetFolder.Lookup> lookups, Cache<File, JsonElement> parsed) {
        private static Kept nothing() {
            return new Kept(new ConcurrentHashMap<>(), Caffeine.newBuilder()
                    .expireAfterAccess(KEPT_UNUSED)
                    .scheduler(Scheduler.systemScheduler())
                    .executor(Runnable::run)
                    .build());
        }
    }
}
