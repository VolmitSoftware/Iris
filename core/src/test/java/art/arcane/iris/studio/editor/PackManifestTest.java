package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PackManifestTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private PackManifest pineCoast() throws IOException {
        return PackReader.fresh(EditorBench.pineCoast(temporary.getRoot().toPath()));
    }

    private static PackManifest numbered(int files, String name) {
        NavigableMap<String, PackManifest.Entry> entries = new TreeMap<>();
        for (int index = 0; index < files; index++) {
            entries.put("biomes/" + name + String.format("%05d", index) + ".json", new PackManifest.Entry("a".repeat(64), index));
        }
        return PackManifest.of("pine-coast", entries);
    }

    @Test
    public void theManifestAndTheRevisionAreThoseOfTheContract() throws IOException {
        assertEquals(EditorBench.fixture("manifest"), pineCoast().page(""));
    }

    @Test
    public void aPageStartsBehindThePathOfTheLastOne() throws IOException {
        JsonObject first = EditorBench.fixture("manifest-page-1");
        assertEquals(EditorBench.fixture("manifest-page-2"), pineCoast().page(first.get("next").getAsString()));
    }

    @Test
    public void pagesHoldEveryFileOnceWithinBothLimits() {
        for (String name : new String[]{"a", "long-name-".repeat(20)}) {
            PackManifest pack = numbered(9_001, name);
            JsonArray files = new JsonArray();
            String after = "";
            int pages = 0;
            for (JsonObject page = pack.page(after); ; page = pack.page(after)) {
                pages++;
                assertTrue(page.getAsJsonArray("files").size() <= PackManifest.PAGE_FILES);
                assertTrue(page.toString().getBytes(StandardCharsets.UTF_8).length < PackManifest.PAGE_BYTES + 1024);
                files.addAll(page.getAsJsonArray("files"));
                if (!page.has("next")) {
                    break;
                }
                after = page.get("next").getAsString();
            }
            assertTrue(pages >= 3);
            assertEquals(pack.page("").get("revision"), pack.page(after).get("revision"));
            assertEquals(9_001, files.asList().stream().map(entry -> entry.getAsJsonArray().get(0).getAsString()).distinct().count());
        }
    }

    @Test
    public void aChangeLeadsToTheRevisionAndTheEventOfTheContract() throws IOException {
        JsonObject event = EditorBench.fixture("event-pack");
        PackManifest before = pineCoast();
        PackManifest after = before.with(Map.of("biomes/plains.json",
                Optional.of(new PackManifest.Entry(EditorBench.fixture("upload-part-1").get("sha256").getAsString(), 22)), "biomes/a/b.json", Optional.empty()));
        assertEquals(event, after.frame(before));
        assertEquals(EditorBench.fixture("event-pack-first"), before.frame(null));
    }

    @Test
    public void aLongListOfFilesIsLeftOutOfTheEvent() {
        JsonObject event = numbered(2_000, "a").frame(numbered(0, "a"));
        assertTrue(event.has("from"));
        assertFalse(event.has("files"));
        assertTrue(numbered(100, "a").frame(numbered(0, "a")).has("files"));
    }
}
