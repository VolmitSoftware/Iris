package art.arcane.iris.modded.command;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.editor.StudioPairing;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ModdedStudioEditorTest {
    // The pack is missing, so an admitted command ends here and no test opens a port.
    private static final String ADMITTED = "Cannot pair Studio. Check the pack folder, studio.editor.port and the console.";
    private static final String CONSOLE_ONLY = "Only the local console can grant Apply.";

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();
    private final List<String> heard = new ArrayList<>();
    private final CommandDispatcher<NativeCommandSource> dispatcher = new CommandDispatcher<>();
    private IrisSettings previousSettings;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void prepare() throws IOException {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisPlatform server = mock(IrisPlatform.class);
        when(server.dataFolder()).thenReturn(temporary.newFolder("iris"));
        when(server.packsFolderNoCreate()).thenReturn(temporary.newFolder("packs"));
        IrisPlatforms.unbind();
        IrisPlatforms.bind(server);
        StudioPairing pairing = new StudioPairing(List::of);
        for (String root : List.of("iris", "ir", "irs")) {
            dispatcher.register(LiteralArgumentBuilder.<NativeCommandSource>literal(root)
                    .then(LiteralArgumentBuilder.<NativeCommandSource>literal("studio").then(ModdedStudioEditor.tree(pairing))));
        }
        dispatcher.register(LiteralArgumentBuilder.<NativeCommandSource>literal("execute")
                .then(LiteralArgumentBuilder.<NativeCommandSource>literal("run").redirect(dispatcher.getRoot())));
    }

    @After
    public void release() {
        IrisPlatforms.unbind();
        IrisSettings.settings = previousSettings;
    }

    private NativeCommandSource source(boolean player) {
        NativeCommandSource source = mock(NativeCommandSource.class);
        if (player) {
            NativeProtocolPlayer sender = mock(NativeProtocolPlayer.class);
            when(source.player()).thenReturn(sender);
            when(source.playerId()).thenReturn(UUID.randomUUID());
        }
        doAnswer(call -> {
            Supplier<NativeCommandText> text = call.getArgument(0);
            heard.add(text.get().getString());
            return null;
        }).when(source).sendSuccess(any(), anyBoolean());
        doAnswer(call -> {
            NativeCommandText text = call.getArgument(0);
            heard.add(text.getString());
            return null;
        }).when(source).sendFailure(any());
        return source;
    }

    private String run(boolean player, String command) throws CommandSyntaxException {
        heard.clear();
        dispatcher.execute(command, source(player));
        return String.join("\n", heard);
    }

    @Test
    public void onlyTheConsoleGrantsWrites() throws CommandSyntaxException {
        assertEquals(ADMITTED, run(false, "iris studio editor apply=true"));
        assertEquals(ADMITTED, run(false, "irs studio editor pack=demo apply=true"));
        assertEquals(CONSOLE_ONLY, run(true, "iris studio editor apply=true"));
        assertEquals(CONSOLE_ONLY, run(true, "iris studio editor demo false true"));
    }

    @Test
    public void anotherEntityDoesNotMakeAPlayerTheConsole() throws CommandSyntaxException {
        assertEquals(CONSOLE_ONLY, run(false, "execute run iris studio editor apply=true"));
        assertEquals("Only the local console can launch Studio on the server computer.",
                run(false, "execute run iris studio editor launch=web"));
    }

    @Test
    public void playersPairForReadingAndPregeneration() throws CommandSyntaxException {
        assertEquals(ADMITTED, run(true, "iris studio editor"));
        assertEquals(ADMITTED, run(true, "iris studio editor pregen=true"));
        assertEquals("Only the local console can launch Studio on the server computer.",
                run(true, "iris studio editor launch=desktop"));
        assertEquals("Studio link closed.", run(true, "iris studio editor stop=true"));
    }

    @Test
    public void unreadableArgumentsOpenNothing() throws CommandSyntaxException {
        String refused = run(false, "iris studio editor apply=yes");

        assertTrue(refused, refused.contains("apply must be true or false"));
        assertTrue(refused, refused.contains("/iris studio editor [pack=<pack>]"));
    }

    @Test
    public void theStudioCommandOffersAndDocumentsIt() {
        assertNotNull(ModdedStudioCommands.tree("studio").build().getChild("editor"));
        assertTrue(ModdedCommandHelp.documents("studio", "editor"));
    }

    @Test
    public void optionsAreSuggestedForTheCurrentWord() {
        assertEquals(List.of("apply=true"), suggestions("iris studio editor pack=demo ap"));
        assertEquals(List.of("launch=desktop", "launch=web"), suggestions("iris studio editor la"));
    }

    private List<String> suggestions(String input) {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, source(false))).join()
                .getList().stream().map(Suggestion::getText).toList();
    }
}
