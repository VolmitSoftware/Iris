package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

public class StudioPairingTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final List<StudioLink> links = new ArrayList<>();
    private final List<StudioLink.Access> granted = new ArrayList<>();
    private final StudioPairing pairing = new StudioPairing(this::open);
    private Path data;
    private Path packs;
    private IOException refusal;
    private boolean undeliverable;

    @Before public void prepare() throws IOException {
        data = temporary.newFolder("config", "iris").toPath();
        packs = temporary.newFolder("elsewhere").toPath();
        Files.createDirectories(packs.resolve("demo/dimensions"));
        Files.writeString(packs.resolve("demo/dimensions/demo.json"), "{}");
        IrisPlatform server = mock(IrisPlatform.class);
        when(server.dataFolder()).thenReturn(data.toFile());
        when(server.packsFolderNoCreate()).thenReturn(packs.toFile());
        IrisPlatforms.unbind();
        IrisPlatforms.bind(server);
    }

    @After public void release() {
        pairing.close();
        IrisPlatforms.unbind();
    }

    /** A real link without its listener, so no test opens a port. */
    private StudioLink open(Path folder, Path workspace, String pack, StudioLink.Access access) throws IOException {
        assertEquals(data, folder);
        for (StudioLink earlier : links) {
            assertTrue("the last link still holds its port", closed(earlier));
        }
        if (refusal != null) throw refusal;
        StudioLink link = spy(new StudioLink(EditorSnapshot.select(workspace, pack), Clock.systemUTC(), access,
                StudioAddress.from(new IrisSettings.IrisSettingsStudioEditor()), mock(StudioCatalog.class), mock(StudioMods.class), List::of));
        doReturn("IRS1.code").when(link).code();
        doReturn("http://127.0.0.1:4242").when(link).url();
        if (undeliverable) doThrow(new IOException("disk is full")).when(link).saveCode(any());
        links.add(link);
        granted.add(access);
        return link;
    }

    private static boolean closed(StudioLink link) {
        try {
            link.pairing(4242);
            return false;
        } catch (IllegalStateException ended) {
            return true;
        }
    }

    private static StudioPairing.Request request(boolean apply, boolean pregen, String launch) {
        return new StudioPairing.Request("demo", false, apply, pregen, launch);
    }

    private static final StudioPairing.Request READ = request(false, false, "manual");
    private static final StudioPairing.Request STOP = new StudioPairing.Request("demo", true, false, false, "manual");

    private static final class Sender implements StudioPairing.Operator {
        private final boolean console;
        private final List<String> heard = new ArrayList<>();
        private final List<String> codes = new ArrayList<>();

        private Sender(boolean console) {
            this.console = console;
        }

        @Override public boolean console() { return console; }

        @Override public void tell(String message) { heard.add(message); }

        @Override public void offerCode(String message, String code) {
            heard.add(message);
            codes.add(code);
        }

        @Override public void offerSite(String message, URI site) { heard.add(message); }
    }

    private List<String> codeFiles() throws IOException {
        try (Stream<Path> files = Files.list(data)) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    @Test public void theConsoleGetsAFileAndNeverACode() throws IOException {
        Sender console = new Sender(true);

        pairing.run(console, request(true, true, "manual"));

        assertEquals(List.of(new StudioLink.Access(true, true)), granted);
        assertEquals(1, codeFiles().size());
        assertEquals("IRS1.code", Files.readString(data.resolve(codeFiles().getFirst())));
        assertEquals(List.of("Studio code for demo saved to " + data.toAbsolutePath().resolve(codeFiles().getFirst())
                + " (Apply and pregeneration control, expires in 10 minutes). Address http://127.0.0.1:4242."), console.heard);
        assertEquals(List.of(), console.codes);
    }

    @Test public void aPlayerPairsForReadingAndPregeneration() throws IOException {
        Sender player = new Sender(false);

        pairing.run(player, request(false, true, "manual"));

        assertEquals(List.of(new StudioLink.Access(false, true)), granted);
        assertEquals(List.of("Copy the Studio code for demo (pregeneration control, expires in 10 minutes)",
                "Open https://iris.volmitsoftware.com/#connect"), player.heard);
        assertEquals(List.of("IRS1.code"), player.codes);
        assertEquals(List.of(), codeFiles());
    }

    @Test public void aPlayerCannotGrantApplyOrLaunchAndKeepsTheLinkOpen() {
        pairing.run(new Sender(true), request(true, false, "manual"));
        Sender player = new Sender(false);

        pairing.run(player, request(true, false, "manual"));
        pairing.run(player, request(false, false, "web"));
        pairing.run(player, request(false, false, "https://example.org"));

        assertEquals(List.of("Only the local console can grant Apply.",
                "Only the local console can launch Studio on the server computer.",
                "Choose launch=manual, launch=web or launch=desktop."), player.heard);
        assertEquals(1, links.size());
        assertFalse(closed(links.getFirst()));
    }

    @Test public void anotherPairingEndsTheLastOne() {
        pairing.run(new Sender(true), READ);
        pairing.run(new Sender(false), READ);

        assertTrue(closed(links.getFirst()));
        assertFalse(closed(links.getLast()));
    }

    @Test public void stoppingEndsThePairingAndItsCodeFile() throws IOException {
        Sender console = new Sender(true);
        pairing.run(console, READ);

        pairing.run(console, STOP);

        assertTrue(closed(links.getFirst()));
        assertEquals(List.of(), codeFiles());
        assertEquals("Studio link closed.", console.heard.getLast());
    }

    @Test public void aStoppedServerHasNoLinkAndTheNextOneCanPairAgain() {
        pairing.run(new Sender(true), READ);

        pairing.close();
        pairing.close();
        assertTrue(closed(links.getFirst()));

        pairing.run(new Sender(true), READ);
        assertFalse(closed(links.getLast()));
    }

    @Test public void aRefusedPackIsExplained() {
        refusal = new IOException("Choose a pack key.");
        Sender console = new Sender(true);

        pairing.run(console, READ);

        assertEquals(List.of("Cannot pair Studio. Check the pack folder, studio.editor.port and the console."), console.heard);
    }

    @Test public void aCodeThatCannotBeDeliveredEndsTheLink() {
        undeliverable = true;
        Sender console = new Sender(true);

        pairing.run(console, READ);

        assertTrue(closed(links.getFirst()));
        assertEquals(List.of("Could not deliver a private Studio code."), console.heard);
    }

    @Test public void unusableSettingsNameTheReason() {
        StudioPairing strict = new StudioPairing((folder, workspace, pack, access) -> {
            throw new IllegalArgumentException("studio.editor.port is out of range.");
        });
        Sender console = new Sender(true);

        strict.run(console, READ);

        assertEquals(List.of("Cannot pair Studio. studio.editor.port is out of range."), console.heard);
    }
}
