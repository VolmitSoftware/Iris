package art.arcane.iris.modded.command;

import art.arcane.iris.studio.editor.IrisEditor;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.util.editor.service.EditorHost;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedEditorHostTest {
    private static final UUID COOPER = UUID.fromString("0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10");
    private final NativeModdedServer server = mock(NativeModdedServer.class);
    private final NativeModdedLoader loader = mock(NativeModdedLoader.class);
    private final ModdedEditorHost host = new ModdedEditorHost(server, loader);

    @Before
    public void prepare() {
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(server).execute(any());
    }

    @Test
    public void namesItselfAsTheLoaderAndTheServerDo() {
        when(loader.platformName()).thenReturn("NeoForge");
        when(server.motd()).thenReturn("§aTwin Peaks");
        when(server.folder()).thenReturn(Path.of("lodge"));
        when(server.playerName(COOPER)).thenReturn(Optional.of("Cooper"), Optional.empty());

        assertEquals("neoforge", host.platform());
        assertEquals("Twin Peaks", host.serverName());
        assertEquals("Cooper", host.playerName(COOPER));
        assertEquals("0f6c1f0e", host.playerName(COOPER));
    }

    @Test
    public void levelTwoPairsAndLevelFourAlsoRunsCommands() {
        List<EditorHost.Admin> answers = new ArrayList<>();
        for (int level : List.of(1, 2, 3, 4)) {
            when(server.operatorLevel(COOPER)).thenReturn(level);
            host.permission(COOPER, IrisEditor.PAIR, answers::add);
            host.permission(COOPER, IrisEditor.COMMANDS, answers::add);
        }
        EditorHost.Admin yes = EditorHost.Admin.ADMIN;
        EditorHost.Admin no = EditorHost.Admin.NOT_ADMIN;
        assertEquals(List.of(no, no, yes, no, yes, no, yes, yes), answers);
        assertEquals("operator level 4", host.grantedBy(IrisEditor.COMMANDS));
    }

    @Test
    public void noticesReachTheirOwnerAndEveryOperator() {
        NativeProtocolPlayer owner = player(COOPER, false);
        NativeProtocolPlayer operator = player(UUID.randomUUID(), true);
        NativeProtocolPlayer guest = player(UUID.randomUUID(), false);
        doAnswer(call -> {
            List.of(owner, operator, guest).forEach(call.<Consumer<NativeProtocolPlayer>>getArgument(0));
            return null;
        }).when(server).forEachPlayer(any());

        host.notice(Optional.of(COOPER), "Cooper's editor paired");

        verify(owner).sendMessage("Iris: Cooper's editor paired");
        verify(operator).sendMessage("Iris: Cooper's editor paired");
        verify(guest, never()).sendMessage(anyString());
    }

    private static NativeProtocolPlayer player(UUID id, boolean operator) {
        NativeProtocolPlayer player = mock(NativeProtocolPlayer.class);
        when(player.id()).thenReturn(id);
        when(player.isGameMaster()).thenReturn(operator);
        return player;
    }
}
