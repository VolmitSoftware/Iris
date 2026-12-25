package art.arcane.iris.studio.editor;

import art.arcane.iris.spi.PlatformScheduler;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

public class StudioCatalogTest {
    private final CatalogPlatform server = new CatalogPlatform();
    private Instant now = Instant.EPOCH;
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    };
    private final StudioCatalog catalog = new StudioCatalog(() -> server.platform, clock);

    @Test
    public void digestFollowsTheContentAndNotTheReadOrOrder() {
        JsonObject first = catalog.current().join();
        assertTrue(first.get("digest").getAsString().matches("[0-9a-f]{64}"));

        server.items = List.of("craft:ruby", "minecraft:stick");
        now = now.plusSeconds(60);
        assertEquals(first, catalog.current().join());
        assertEquals(first, new StudioCatalog(() -> server.platform, clock).current().join());

        server.items = List.of("craft:ruby", "minecraft:stick", "craft:opal");
        now = now.plusSeconds(60);
        assertNotEquals(first.get("digest"), catalog.current().join().get("digest"));
    }

    @Test
    public void digestCoversTheProvidersAndNotTheVersions() {
        JsonObject first = catalog.current().join();

        when(server.platform.irisVersion()).thenReturn("9.9.9");
        when(server.platform.minecraftVersion()).thenReturn("27.1");
        now = now.plusSeconds(60);
        JsonObject updated = catalog.current().join();
        assertEquals("9.9.9", updated.get("version").getAsString());
        assertEquals("27.1", updated.get("minecraft").getAsString());
        assertEquals(first.get("digest"), updated.get("digest"));

        server.mobs = List.of("mobs:king");
        now = now.plusSeconds(60);
        assertNotEquals(first.get("digest"), catalog.current().join().get("digest"));
    }

    @Test
    public void pluginsWithoutAllTheirBlocksAreNamedAndChangeTheDigest() {
        JsonObject complete = catalog.current().join();
        assertEquals("[]", complete.get("incompleteBlocks").toString());

        server.incompleteBlocks = List.of("craftengine", "nexo");
        now = now.plusSeconds(60);
        JsonObject incomplete = catalog.current().join();
        assertEquals("[\"craftengine\",\"nexo\"]", incomplete.get("incompleteBlocks").toString());
        assertNotEquals(complete.get("digest"), incomplete.get("digest"));
    }

    @Test
    public void unchangedRegistriesKeepTheBuiltBody() {
        JsonObject first = catalog.current().join();
        assertSame(first, catalog.current().join());
        assertEquals("repeated requests do not return to the server thread", 1, server.reads.get());

        now = now.plusSeconds(60);
        assertSame(first, catalog.current().join());
        assertEquals(2, server.reads.get());
    }

    @Test
    public void requestsShareOneReadInProgress() {
        server.hold = true;
        CompletableFuture<JsonObject> first = catalog.current();
        CompletableFuture<JsonObject> second = catalog.current();
        now = now.plusSeconds(60);
        assertSame(first, second);
        assertSame(first, catalog.current());
        assertFalse(first.isDone());

        server.run(server.held);
        assertEquals("26.4.1", first.join().get("minecraft").getAsString());
        assertEquals(1, server.reads.get());
    }

    @Test
    public void aServerThatTakesNoTasksFailsTheRead() {
        PlatformScheduler scheduler = server.platform.scheduler();
        doThrow(new IllegalStateException("disabled")).when(scheduler).global(any());

        assertTrue(catalog.current().isCompletedExceptionally());
    }
}
