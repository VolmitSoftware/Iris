package art.arcane.iris.studio.editor;

import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackWatchTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final List<JsonObject> events = new ArrayList<>();
    private final PackWatch watch = new PackWatch(new PackReader(new EditorBench.Time()), events::add);
    private Path packs;
    private EditorSnapshot pack;

    @Before
    public void prepare() throws IOException {
        packs = temporary.getRoot().toPath();
        pack = EditorBench.pineCoast(packs);
    }

    @Test
    public void aNamedPackIsToldAtFirstAndWhenItChanges() throws IOException {
        assertEquals(Optional.empty(), watch.enter("pine-coast"));
        watch.look(packs);
        assertEquals(List.of(EditorBench.fixture("event-pack-first")), events);
        watch.look(packs);
        assertEquals(1, events.size());

        EditorBench.write(pack, "biomes/plains.json", "{\"name\":\"Wide Plains\"}");
        Files.delete(pack.root().resolve("biomes/a/b.json"));
        watch.look(packs);
        assertEquals(EditorBench.fixture("event-pack"), events.getLast());
        assertEquals(events.getLast().get("revision").getAsString(), watch.enter("pine-coast").orElseThrow());
    }

    @Test
    public void anAppliedChangeIsToldOnce() throws IOException {
        watch.enter("pine-coast");
        watch.look(packs);
        EditorBench.write(pack, "biomes/plains.json", "{\"name\":\"Wide Plains\"}");
        watch.written(PackReader.fresh(pack));
        watch.look(packs);
        assertEquals(2, events.size());
        assertEquals("[\"biomes/plains.json\"]", events.getLast().getAsJsonObject("files").keySet().stream().map(name -> "\"" + name + "\"").toList().toString());
    }

    @Test
    public void packsNobodyNamesAreNotRead() throws IOException {
        EditorBench.write(pack, "biomes/large.json", "{}");
        watch.enter("pine-coast");
        watch.enter("pine-coast");
        watch.leave("pine-coast");
        watch.look(packs);
        assertEquals("one stream is left", 1, events.size());
        watch.leave("pine-coast");
        EditorBench.write(pack, "biomes/plains.json", "{}");
        watch.look(packs);
        watch.written(PackReader.fresh(pack));
        assertEquals(1, events.size());
        assertEquals("what was seen is gone with the last stream", Optional.empty(), watch.enter("pine-coast"));
    }

    @Test
    public void aPackThatCannotBeReadLeavesTheOthers() throws IOException {
        Path other = Files.createDirectories(packs.resolve("coast/dimensions"));
        Files.writeString(other.resolve("coast.json"), "{}");
        Files.createSymbolicLink(packs.resolve("coast/biomes"), pack.root());
        watch.enter("coast");
        watch.enter("missing");
        watch.enter("pine-coast");
        assertThrows(IOException.class, () -> watch.look(packs));
        assertEquals(1, events.size());
        assertTrue(events.getFirst().toString().contains("pine-coast"));
    }
}
