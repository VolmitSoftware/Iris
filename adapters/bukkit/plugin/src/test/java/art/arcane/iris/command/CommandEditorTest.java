package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.studio.editor.IrisEditorCommands;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.director.DirectorEngineOptions;
import art.arcane.volmlib.util.director.compat.DirectorEngineFactory;
import art.arcane.volmlib.util.director.help.DirectorMiniMenu;
import art.arcane.volmlib.util.director.runtime.DirectorInvocation;
import art.arcane.volmlib.util.director.runtime.DirectorRuntimeEngine;
import art.arcane.volmlib.util.director.runtime.DirectorSender;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class CommandEditorTest {
    private static final UUID COOPER = UUID.fromString("0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10");
    private final IrisEditorCommands commands = mock(IrisEditorCommands.class);
    private final DirectorSender invoker = mock(DirectorSender.class);
    private final List<IrisEditorCommands.Sender> senders = new ArrayList<>();
    private DirectorRuntimeEngine engine;

    @Before
    public void prepare() {
        when(invoker.getName()).thenReturn("Console");
        doAnswer(call -> senders.add(call.getArgument(0))).when(commands).status(any());
        engine = DirectorEngineFactory.create(new CommandEditor(commands),
                DirectorEngineOptions.builder().textResolver(IrisLanguage.directorResolver()).build());
    }

    @After
    public void release() {
        DirectorContext.remove();
    }

    private boolean run(CommandSender sender, String... words) {
        DirectorContext.touch(new VolmitSender(sender));
        return engine.execute(new DirectorInvocation(invoker, "editor", List.of(words))).isSuccess();
    }

    private static Player player(String address) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(COOPER);
        when(player.getAddress()).thenReturn(new InetSocketAddress(address, 40000));
        when(player.hasPermission("iris.editor.pair")).thenReturn(true);
        return player;
    }

    @Test
    public void optionsReachThePairingAsTheyWereTyped() {
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        assertTrue(run(console, "pair"));
        verify(commands).pair(any(), eq(new IrisEditorCommands.Options("", "", "", "", "")));
        assertTrue(run(console, "pair", "scopes=read,monitor,pregen,apply,apply:commands", "pack=pine-coast", "label=[my", "laptop]", "expires=12h", "packs=demo,pine-coast"));
        verify(commands).pair(any(), eq(new IrisEditorCommands.Options("my laptop", "read,monitor,pregen,apply,apply:commands", "demo,pine-coast", "pine-coast", "12h")));
    }

    @Test
    public void tokensAndRevokeTakeTheirValueWithOrWithoutItsName() {
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        assertTrue(run(console, "tokens"));
        verify(commands).tokens(any(), eq(1));
        assertTrue(run(console, "tokens", "page=2"));
        verify(commands).tokens(any(), eq(2));
        assertTrue(run(console, "revoke", "tok_a"));
        verify(commands).revoke(any(), eq("tok_a"));
        assertTrue(run(console, "revoke", "token=all"));
        verify(commands).revoke(any(), eq("all"));
    }

    @Test
    public void onlyTheConsoleAndPlayersArePairedWith() {
        try (MockedStatic<ComponentMessenger> messages = mockStatic(ComponentMessenger.class)) {
            for (CommandSender refused : List.of(mock(BlockCommandSender.class), mock(RemoteConsoleCommandSender.class))) {
                run(refused, "status");
            }
        }
        assertEquals(List.of(), senders);
        run(mock(ConsoleCommandSender.class), "status");
        run(player("192.0.2.7"), "status");
        assertEquals(List.of(Optional.empty(), Optional.of(COOPER)), senders.stream().map(IrisEditorCommands.Sender::player).toList());
    }

    @Test
    public void aNearSpellingAsksForTheSamePermission() {
        Player cooper = player("192.0.2.7");
        when(cooper.hasPermission("iris.all")).thenReturn(true);
        when(cooper.hasPermission("iris.editor.pair")).thenReturn(false);
        try (MockedStatic<ComponentMessenger> messages = mockStatic(ComponentMessenger.class)) {
            run(cooper, "status");
            messages.verify(() -> ComponentMessenger.sendSection(eq(cooper), contains("iris.editor.pair")));
        }
        assertEquals(List.of(), senders);
    }

    @Test
    public void commandsNeedTheConsoleOrTheirOwnPermission() {
        Player cooper = player("192.0.2.7");
        run(cooper, "status");
        when(cooper.hasPermission("iris.editor.commands")).thenReturn(true);
        run(cooper, "status");
        run(mock(ConsoleCommandSender.class), "status");
        assertEquals(List.of(false, true, true), senders.stream().map(IrisEditorCommands.Sender::mayRunCommands).toList());
    }

    @Test
    public void onlyPlayersAtTheServersComputerAreNearby() {
        run(player("127.0.0.1"), "status");
        run(player("192.0.2.7"), "status");
        run(mock(ConsoleCommandSender.class), "status");
        assertEquals(List.of(true, false, false), senders.stream().map(IrisEditorCommands.Sender::nearby).toList());
    }

    @Test
    public void completionsAreForThoseWhoMayPair() {
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        DirectorContext.touch(new VolmitSender(console));
        assertEquals(List.of(), scopes("read,ap"));
        when(console.hasPermission("iris.editor.pair")).thenReturn(true);
        assertEquals(List.of("scopes=read,apply", "scopes=read,apply:commands"), scopes("read,ap"));
    }

    private List<String> scopes(String typed) {
        return engine.tabComplete(new DirectorInvocation(invoker, "editor", List.of("pair", "scopes=" + typed))).stream()
                .filter(value -> !value.equals("scopes=" + typed)).toList();
    }

    @Test
    public void itsOwnPermissionOpensItWithoutTheWholeTree() {
        Player cooper = player("192.0.2.7");
        when(cooper.hasPermission("iris.editor.pair")).thenReturn(false);
        try (MockedStatic<J> scheduling = mockStatic(J.class);
             MockedStatic<ComponentMessenger> messages = mockStatic(ComponentMessenger.class)) {
            new CommandSVC().executeRoot(cooper, "iris", new String[]{"editor", "pair"});
            scheduling.verifyNoInteractions();
            messages.verify(() -> ComponentMessenger.sendSection(eq(cooper), contains("iris.editor.pair")));

            when(cooper.hasPermission("iris.editor.pair")).thenReturn(true);
            new CommandSVC().executeRoot(cooper, "iris", new String[]{"editor", "pair"});
            scheduling.verify(() -> J.aBukkit(any(Runnable.class)));
            verify(cooper, never()).hasPermission("iris.all");
        }
    }

    @Test
    public void theRootCommandOffersIt() {
        try (MockedStatic<Iris> iris = mockStatic(Iris.class)) {
            DirectorRuntimeEngine root = DirectorEngineFactory.create(new CommandIris(), DirectorEngineOptions.builder().build());
            assertEquals(List.of("pair", "revoke", "status", "tokens"), names(root, "editor"));
            assertTrue(names(root, "studio").stream().noneMatch("editor"::equals));
        }
    }

    private static List<String> names(DirectorRuntimeEngine engine, String group) {
        return DirectorMiniMenu.resolveHelp(engine, List.of(group)).orElseThrow().entries().stream().map(entry -> entry.getDescriptor().getName()).sorted().toList();
    }
}
