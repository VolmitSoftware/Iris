package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.PairingCode;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.TextKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

public class IrisEditorCommandsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final CatalogPlatform server = new CatalogPlatform();
    private final EditorBench.Ways ways = new EditorBench.Ways();
    private final EditorBench.Time clock = new EditorBench.Time();
    private final Console console = new Console(Optional.empty());
    private final Console player = new Console(Optional.of(EditorBench.COOPER));
    private PlainPack demo;
    private IrisEditor editor;
    private IrisEditorCommands commands;

    private static final class Console implements IrisEditorCommands.Sender {
        private final Optional<UUID> player;
        private final List<String> lines = new ArrayList<>();
        private List<IrisEditorCommands.Button> buttons = List.of();
        private boolean nearby;
        private boolean mayRunCommands;

        private Console(Optional<UUID> player) {
            this.player = player;
            mayRunCommands = player.isEmpty();
        }

        @Override
        public Optional<UUID> player() {
            return player;
        }

        @Override
        public boolean nearby() {
            return nearby;
        }

        @Override
        public boolean mayRunCommands() {
            return mayRunCommands;
        }

        @Override
        public String text(TextKey key, MessageArgument... arguments) {
            return IrisLanguage.plain(key, arguments);
        }

        @Override
        public void tell(IrisEditorCommands.Tone tone, String line) {
            lines.add(tone + " " + line);
        }

        @Override
        public void offer(IrisEditorCommands.Tone tone, String line, List<IrisEditorCommands.Button> offered) {
            assertTrue("the console cannot press anything", player.isPresent());
            lines.add(tone + " " + line);
            buttons = offered;
        }

        private String last() {
            return lines.getLast();
        }
    }

    @Before
    public void prepare() throws IOException {
        Path folder = temporary.getRoot().toPath().toRealPath();
        Path packs = Files.createDirectory(folder.resolve("packs"));
        demo = new PlainPack(packs);
        EditorBench.pineCoast(packs);
        when(server.platform.packsFolderNoCreate()).thenReturn(packs.toFile());
        editor = new IrisEditor(new EditorBench.Host(), folder, () -> server.platform, List::of, List::of, clock, ways);
        commands = new IrisEditorCommands(() -> editor);
        editor.start();
    }

    @After
    public void release() {
        editor.close();
        demo.close();
    }

    private static IrisEditorCommands.Options options(String scopes, String packs, String pack, String expires) {
        return new IrisEditorCommands.Options("laptop", scopes, packs, pack, expires);
    }

    private static PairingCode code(String url) {
        String code = url.substring(url.indexOf("IRS1."));
        return PairingCode.decode(IrisEditor.SPEC.product(), code.contains("?") ? code.substring(0, code.indexOf('?')) : code);
    }

    @Test
    public void pregenLinksCarryOnlyTheDestinationAndNeedNoNewGrant() {
        UUID watch = UUID.randomUUID();
        commands.watchPregen(console, watch);
        commands.watchPregen(player, watch);
        String url = player.buttons.getFirst().value();
        assertTrue(url, url.matches("https?://[^#?]+/#/pregen/[a-f0-9]{16}/" + watch));
        assertEquals(IrisEditorCommands.Press.OPEN, player.buttons.getFirst().press());
        assertEquals(url, player.buttons.getLast().value());
        assertTrue(console.lines.getFirst().endsWith(url));
        assertEquals(List.of(IrisEditorCommands.ALL), commands.tokenNames());
        new IrisEditorCommands(() -> null).watchPregen(console, watch);
        assertEquals(1, console.lines.size());
    }

    @Test
    public void theConsoleGetsTheLinkAndWhatItAllows() {
        commands.pair(console, options("", "", "", ""));
        String ready = "GOOD Link ready. Open it within 10 minutes: ";
        assertTrue(console.lines.getFirst(), console.lines.getFirst().startsWith(ready + "https://iris.volmitsoftware.com/#/pair/IRS1."));
        PairingCode code = code(console.lines.getFirst());
        assertEquals(List.of("INFO Scopes read, monitor, pregen, apply; all packs; ends after 7d unused; token " + code.tokenId()), console.lines.subList(1, 2));
        assertEquals("a console may be far away", Optional.empty(), code.directUrl());

        commands.pair(console, options("read,apply", "demo, pine-coast", "pine-coast", "12h"));
        assertTrue(console.lines.get(2), console.lines.get(2).endsWith("?pack=pine-coast"));
        assertEquals(List.of("demo", "pine-coast"), code(console.lines.get(2)).folders());
        assertTrue(console.last(), console.last().startsWith("INFO Scopes read, apply; packs demo, pine-coast; ends after 12h unused; token tok_"));
    }

    @Test
    public void aPlayerGetsButtons() {
        player.nearby = true;
        commands.pair(player, options("", "", "", ""));
        assertEquals(List.of("GOOD Link ready. Open it within 10 minutes"), player.lines);
        assertEquals(List.of("Open editor", "Copy", "Revoke"), player.buttons.stream().map(IrisEditorCommands.Button::label).toList());
        PairingCode code = code(player.buttons.getFirst().value());
        assertEquals(Optional.of("http://127.0.0.1:9798"), code.directUrl());
        assertEquals(player.buttons.getFirst().value(), player.buttons.get(1).value());
        assertEquals("/iris editor revoke " + code.tokenId(), player.buttons.get(2).value());
        assertEquals(Optional.of(EditorBench.COOPER), editor.service().context().orElseThrow().tokens().openPairings().getFirst().grant().admin());
    }

    @Test
    public void whatCannotBePairedIsRefusedWithWhatToType() {
        List<IrisEditorCommands.Options> refused = List.of(options("fly", "", "", ""), options("", "", "", "soon"), options("", "../demo", "", ""), options("", "missing", "", ""),
                options("", "", "missing", ""), options("", "demo", "pine-coast", ""), options("read,apply:commands", "", "", ""));
        List<String> replies = List.of("Unknown scope fly; scopes are read, monitor, pregen, apply, apply:commands", "expires takes a number with d, h or m, such as 7d",
                "packs take pack folder names such as overworld; ../demo is not one", "No pack missing; packs are demo, pine-coast", "No pack missing; packs are demo, pine-coast",
                "pack pine-coast is not in packs=", "apply:commands lets the editor write files that run console commands; it needs iris.editor.commands or the console");
        for (int index = 0; index < refused.size(); index++) {
            commands.pair(player, refused.get(index));
            assertEquals("BAD " + replies.get(index), player.last());
        }
        assertEquals("nothing opened for them", List.of(), ways.calls);
        player.mayRunCommands = true;
        commands.pair(player, options("read,apply:commands", "", "", ""));
        assertEquals("GOOD Link ready. Open it within 10 minutes", player.last());
        IrisSettings.settings.getEditor().listenerEnabled = false;
        IrisSettings.settings.getEditor().relayEnabled = false;
        editor.service().settings(IrisEditorSettings.read(IrisSettings.settings.getEditor(), line -> { }));
        commands.pair(console, options("", "", "", ""));
        assertEquals("BAD Nothing can reach this server: enable editor.listenerEnabled or editor.relayEnabled", console.last());
    }

    @Test
    public void statusIsTwoLinesOrOneWithDetails() {
        commands.status(console);
        assertEquals("INFO Editor ready | listener waits for the first pairing | relay waits for the first pairing | 0 tokens | 0 streams", console.lines.getFirst());
        assertTrue(console.lines.get(1), console.lines.get(1).startsWith("INFO Fingerprint sha256:"));
        commands.status(player);
        assertEquals(1, player.lines.size());
        assertEquals("Details", player.buttons.getFirst().label());
        assertEquals(2, player.buttons.getFirst().hover().lines().count());
    }

    private String token(int index) throws Exception {
        EditorTokens<IrisEditorScope> tokens = editor.service().context().orElseThrow().tokens();
        EditorTokens.Pairing<IrisEditorScope> link = tokens.pair(new EditorTokens.Grant<>("browser " + index, Optional.empty(), List.of(IrisEditorScope.READ), List.of(), Duration.ofDays(7)));
        return tokens.exchange(link.tokenId(), link.secret(), Optional.of("Chrome on macOS")).getValue().id();
    }

    @Test
    public void tokensComeEightAtATime() throws Exception {
        commands.tokens(console, 1);
        assertEquals(List.of("INFO No editor tokens."), console.lines);
        String first = token(0);
        commands.tokens(player, 1);
        assertTrue(player.last(), player.last().matches("INFO " + first + " \"browser 0\" \\| read \\| expires \\S+ \\| last used \\S+ \\| Chrome on macOS \\| streams 0"));
        assertEquals("/iris editor revoke " + first, player.buttons.getFirst().value());
        for (int index = 1; index < 10; index++) {
            token(index);
        }
        console.lines.clear();
        commands.tokens(console, 1);
        assertEquals(9, console.lines.size());
        assertEquals("INFO Page 1/2", console.last());
        commands.tokens(player, 2);
        assertEquals("/iris editor tokens page=1", player.buttons.getFirst().value());
        console.lines.clear();
        commands.tokens(console, 99);
        assertEquals(3, console.lines.size());
        assertEquals("INFO Page 2/2", console.last());
    }

    @Test
    public void tokensAndLinksEnd() throws Exception {
        String first = token(0);
        token(1);
        token(2);
        commands.pair(player, options("", "", "", ""));
        String link = code(player.buttons.getFirst().value()).tokenId();
        assertEquals(5, commands.tokenNames().size());
        assertTrue(commands.tokenNames().containsAll(List.of("all", first, link)));
        commands.revoke(console, first);
        assertEquals("GOOD Revoked 1 token; its connections closed.", console.last());
        commands.revoke(console, first);
        assertEquals("BAD No token " + first + ".", console.last());
        commands.revoke(console, " ");
        assertEquals("BAD Name a token id, or all", console.last());
        commands.revoke(console, "all");
        assertEquals("GOOD Revoked 3 tokens; their connections closed.", console.last());
        assertEquals(List.of("all"), commands.tokenNames());
    }

    @Test
    public void anEditorThatIsOffSaysHowToTurnItOn() {
        IrisSettings.settings.getEditor().enabled = false;
        editor.service().settings(IrisEditorSettings.read(IrisSettings.settings.getEditor(), line -> { }));
        IrisEditorCommands none = new IrisEditorCommands(() -> null);
        for (IrisEditorCommands each : List.of(commands, none)) {
            console.lines.clear();
            each.pair(console, options("", "", "", ""));
            each.status(console);
            each.tokens(console, 1);
            each.revoke(console, "all");
            assertEquals(4, console.lines.stream().filter("BAD Editor not running; set editor.enabled to true in iris.json"::equals).count());
        }
        assertEquals(List.of("all"), none.tokenNames());
        assertEquals(List.of(), none.packNames());
        assertEquals(List.of("demo", "pine-coast"), commands.packNames());
        assertEquals(List.of("read", "monitor", "pregen", "apply", "apply:commands"), IrisEditorCommands.scopeNames());
        assertFalse(ways.calls.contains("listen 9798"));
    }

    @Test
    public void listsAreCompletedWordByWord() {
        List<String> names = List.of("read", "apply", "apply:commands");
        assertEquals(names, IrisEditorCommands.complete("", names));
        assertEquals(names, IrisEditorCommands.complete("ap", names));
        assertEquals(List.of("read,apply", "read,apply:commands"), IrisEditorCommands.complete("read,ap", names));
        assertEquals(List.of(), IrisEditorCommands.complete("read,apply,apply:commands,", names));
    }
}
