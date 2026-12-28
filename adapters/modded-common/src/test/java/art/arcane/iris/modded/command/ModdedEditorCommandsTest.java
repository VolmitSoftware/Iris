package art.arcane.iris.modded.command;

import art.arcane.iris.studio.editor.IrisEditorCommands;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSources;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedEditorCommandsTest {
    private static final IrisEditorCommands.Options PLAIN = new IrisEditorCommands.Options("", "", "", "", "");
    private final IrisEditorCommands commands = mock(IrisEditorCommands.class);
    private final CommandDispatcher<NativeCommandSource> dispatcher = new CommandDispatcher<>();
    private final List<String> heard = new ArrayList<>();
    private final List<IrisEditorCommands.Sender> senders = new ArrayList<>();

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void prepare() {
        dispatcher.register(new ModdedEditorCommands(commands, Runnable::run).build());
        doAnswer(call -> senders.add(call.getArgument(0))).when(commands).status(any());
    }

    private NativeCommandSource source(UUID player) {
        NativeCommandSource source = mock(NativeCommandSource.class);
        when(source.isGameMaster()).thenReturn(true);
        when(source.isConsole()).thenReturn(player == null);
        when(source.isPlayer()).thenReturn(player != null);
        when(source.playerId()).thenReturn(player);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(source).execute(any());
        doAnswer(call -> heard.add(call.<Supplier<NativeCommandText>>getArgument(0).get().getString())).when(source).sendSuccess(any(), anyBoolean());
        doAnswer(call -> heard.add(call.<NativeCommandText>getArgument(0).getString())).when(source).sendFailure(any());
        return source;
    }

    @Test
    public void onlyTheConsoleAndPlayersArePairedWith() throws CommandSyntaxException {
        NativeCommandSources sources = new NativeCommandSources();
        for (NativeCommandSource refused : List.of(sources.commandBlock(), sources.commandBlockAsPlayer(), sources.function(),
                sources.functionAsPlayer(), sources.remoteConsole(), sources.playerAsEntity(), sources.playerAsOtherPlayer())) {
            dispatcher.execute("editor status", refused);
        }
        assertEquals(List.of(), senders);

        dispatcher.execute("editor status", sources.console());
        dispatcher.execute("editor status", sources.consoleAsPlayer());
        dispatcher.execute("editor status", sources.player());
        assertEquals(List.of(Optional.empty(), Optional.empty(), Optional.of(NativeCommandSources.PLAYER)),
                senders.stream().map(IrisEditorCommands.Sender::player).toList());
    }

    @Test
    public void commandsNeedTheConsoleOrLevelFour() throws CommandSyntaxException {
        NativeCommandSource operator = source(NativeCommandSources.PLAYER);
        dispatcher.execute("editor status", operator);
        when(operator.isOwner()).thenReturn(true);
        dispatcher.execute("editor status", operator);
        dispatcher.execute("editor status", source(null));
        assertEquals(List.of(false, true, true), senders.stream().map(IrisEditorCommands.Sender::mayRunCommands).toList());
    }

    @Test
    public void onlyPlayersAtTheServersComputerAreNearby() throws CommandSyntaxException {
        NativeCommandSources sources = new NativeCommandSources();
        sources.address(new InetSocketAddress("127.0.0.1", 40000));
        dispatcher.execute("editor status", sources.player());
        sources.address(new InetSocketAddress("192.0.2.7", 40000));
        dispatcher.execute("editor status", sources.player());
        dispatcher.execute("editor status", sources.console());
        assertEquals(List.of(true, false, false), senders.stream().map(IrisEditorCommands.Sender::nearby).toList());
    }

    @Test
    public void plainOperatorsMayUseItAndNobodyBelow() {
        LiteralCommandNode<NativeCommandSource> editor = new ModdedEditorCommands(commands, Runnable::run).build().build();
        NativeCommandSource source = mock(NativeCommandSource.class);
        assertFalse(editor.getRequirement().test(source));
        when(source.isGameMaster()).thenReturn(true);
        assertTrue(editor.getRequirement().test(source));
    }

    @Test
    public void optionsComeInAnyOrder() throws CommandSyntaxException {
        dispatcher.execute("editor pair", source(null));
        verify(commands).pair(any(), eq(PLAIN));
        dispatcher.execute("editor pair pack=pine-coast expires=12h  label=[my laptop] packs=pine-coast,demo scopes=read,apply:commands", source(null));
        verify(commands).pair(any(), eq(new IrisEditorCommands.Options("my laptop", "read,apply:commands", "pine-coast,demo", "pine-coast", "12h")));
    }

    @Test
    public void nothingIsGuessed() throws CommandSyntaxException {
        String options = "; options are label, scopes, packs, pack, expires";
        for (List<String> wrong : List.of(List.of("apply=true", "Unknown option apply" + options), List.of("packs=a, b", "Unknown option b" + options),
                List.of("pack=a pack=b", "pack is given twice"), List.of("label=[my laptop", "label=[ is not closed"))) {
            assertEquals(wrong.get(1), assertThrows(IllegalArgumentException.class, () -> ModdedEditorCommands.options(wrong.get(0))).getMessage());
        }
        dispatcher.execute("editor pair demo", source(null));
        assertEquals(List.of("Unknown option demo" + options), heard);
    }

    @Test
    public void tokensAndPagesComeWithOrWithoutTheirName() throws CommandSyntaxException {
        for (String command : List.of("tokens", "tokens 2", "tokens page=3", "revoke tok_a", "revoke token=all", "revoke")) {
            dispatcher.execute("editor " + command, source(null));
        }
        verify(commands).tokens(any(), eq(1));
        verify(commands).tokens(any(), eq(2));
        verify(commands).tokens(any(), eq(3));
        verify(commands).revoke(any(), eq("tok_a"));
        verify(commands).revoke(any(), eq("all"));
        verify(commands).revoke(any(), eq(""));

        dispatcher.execute("editor tokens many", source(null));
        assertEquals(List.of("page takes a number"), heard);
        verify(commands, org.mockito.Mockito.times(3)).tokens(any(), anyInt());
    }

    @Test
    public void answersReachTheSender() throws CommandSyntaxException {
        doAnswer(call -> {
            IrisEditorCommands.Sender sender = call.getArgument(0);
            sender.tell(IrisEditorCommands.Tone.GOOD, "done");
            sender.offer(IrisEditorCommands.Tone.GOOD, "Link ready", List.of(
                    new IrisEditorCommands.Button("Open editor", "Open in your browser", IrisEditorCommands.Press.OPEN, "https://iris.volmitsoftware.com/#/pair/IRS1.x"),
                    new IrisEditorCommands.Button("Copy", "Copy the link", IrisEditorCommands.Press.COPY, "https://iris.volmitsoftware.com/#/pair/IRS1.x"),
                    new IrisEditorCommands.Button("Revoke", "Cancel", IrisEditorCommands.Press.SUGGEST, "/iris editor revoke tok_a")));
            sender.offer(IrisEditorCommands.Tone.INFO, "", List.of(
                    new IrisEditorCommands.Button("Page 1/2", "/iris editor tokens page=2", IrisEditorCommands.Press.RUN, "/iris editor tokens page=2")));
            return null;
        }).when(commands).pair(any(), any());
        dispatcher.execute("editor pair", source(NativeCommandSources.PLAYER));
        assertEquals(List.of("done", "Link ready [Open editor] [Copy] [Revoke]", "[Page 1/2]"), heard);
    }

    @Test
    public void aFailureIsToldInsteadOfLost() throws CommandSyntaxException {
        doAnswer(call -> {
            throw new IllegalStateException("disk full");
        }).when(commands).revoke(any(), anyString());
        dispatcher.execute("editor revoke all", source(null));
        assertEquals(List.of("disk full"), heard);
    }

    @Test
    public void theWordBeingTypedIsCompleted() {
        when(commands.packNames()).thenReturn(List.of("demo", "pine-coast"));
        when(commands.tokenNames()).thenReturn(List.of("all", "tok_a"));
        assertEquals(List.of("expires=", "label=", "pack=", "packs=", "scopes="), suggestions("editor pair "));
        assertEquals(List.of("pack=", "packs="), suggestions("editor pair label=x pa"));
        assertEquals(List.of("expires=", "label=", "packs="), suggestions("editor pair pack=demo scopes=read "));
        assertEquals(List.of("read,apply", "read,apply:commands"), suggestions("editor pair pack=demo scopes=read,ap"));
        assertEquals(List.of("demo,pine-coast"), suggestions("editor pair packs=demo,"));
        assertEquals(List.of("pine-coast"), suggestions("editor pair pack=pi"));
        assertEquals(List.of("tok_a"), suggestions("editor revoke t"));
    }

    private List<String> suggestions(String input) {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, source(null))).join().getList().stream().map(Suggestion::getText).toList();
    }

    @Test
    public void theRootCommandOffersAndDocumentsIt() {
        LiteralCommandNode<NativeCommandSource> root = ModdedCommandTree.rootTree().build();
        assertNotNull(root.getChild("editor").getCommand());
        for (String command : List.of("pair", "status", "tokens", "revoke")) {
            assertNotNull(command, root.getChild("editor").getChild(command).getCommand());
            assertTrue(command, ModdedCommandHelp.documents("editor", command));
        }
        assertTrue(ModdedCommandHelp.documents("", "editor"));
        assertNull(root.getChild("studio").getChild("editor"));
        assertFalse(ModdedCommandHelp.documents("studio", "editor"));
    }
}
