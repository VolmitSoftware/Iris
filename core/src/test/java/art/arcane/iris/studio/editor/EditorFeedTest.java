package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class EditorFeedTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final AtomicInteger closed = new AtomicInteger();
    private EditorBench.Desk desk;
    private JsonObject changed;

    @Before
    public void prepare() throws IOException {
        desk = new EditorBench.Desk(temporary.getRoot().toPath());
        changed = EditorBench.fixture("event-pack");
    }

    private EditorFeed feed(String pack, String revision, List<String> packs, IrisEditorScope... scopes) throws IOException {
        return new EditorFeed(desk.pair(packs, scopes), pack, revision, new JsonArray(), null, closed::incrementAndGet);
    }

    @Test
    public void aStreamHearsOfItsPackOnly() throws IOException {
        assertEquals(changed, feed("pine-coast", changed.get("from").getAsString(), List.of(), IrisEditorScope.READ).take(changed));
        assertNull(feed("overworld", null, List.of(), IrisEditorScope.READ).take(changed));
        assertNull(feed(null, null, List.of(), IrisEditorScope.READ).take(changed));
        EditorFeed current = feed("pine-coast", changed.get("revision").getAsString(), List.of(), IrisEditorScope.READ);
        assertNull("the first frame said it", current.take(changed));
    }

    @Test
    public void packsAreThoseThePairingReachesAndToldWhenTheyChange() throws IOException {
        JsonObject event = EditorBench.fixture("packs");
        event.addProperty("type", "packs");
        EditorFeed feed = feed(null, null, List.of("pine-coast"), IrisEditorScope.READ);
        assertEquals(EditorBench.fixture("event-packs"), feed.take(event.deepCopy()));
        event.getAsJsonArray("packs").get(0).getAsJsonObject().addProperty("active", false);
        assertNull("another pack changed", feed.take(event.deepCopy()));
        event.getAsJsonArray("packs").get(1).getAsJsonObject().addProperty("active", true);
        assertEquals(1, feed.take(event.deepCopy()).getAsJsonArray("packs").size());
        assertNull(feed.take(event.deepCopy()));
    }

    @Test
    public void theMonitorIsForItsScope() throws IOException {
        JsonObject event = EditorBench.fixture("event-monitor");
        assertNull(feed(null, null, List.of(), IrisEditorScope.READ).take(event));
        EditorFeed pregen = feed(null, null, List.of(), IrisEditorScope.READ, IrisEditorScope.MONITOR, IrisEditorScope.PREGEN);
        assertEquals(event, pregen.take(event));
        assertNull(pregen.take(event));
        JsonObject shown = feed(null, null, List.of(), IrisEditorScope.READ, IrisEditorScope.MONITOR).take(event);
        assertNull("only who may control a job learns its id and world", shown.getAsJsonObject("pregen").get("job"));
        assertNull(shown.getAsJsonObject("pregen").get("world"));
        assertEquals(event.getAsJsonObject("pregen").get("generated"), shown.getAsJsonObject("pregen").get("generated"));
    }

    @Test
    public void theEndIsToldForANamedPack() throws IOException {
        feed(null, null, List.of(), IrisEditorScope.READ).closed();
        assertEquals(0, closed.get());
        feed("pine-coast", null, List.of(), IrisEditorScope.READ).closed();
        assertEquals(1, closed.get());
    }
}
