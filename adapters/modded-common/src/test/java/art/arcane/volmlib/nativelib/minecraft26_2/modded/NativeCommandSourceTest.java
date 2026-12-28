package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeCommandSourceTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final NativeCommandSources sources = new NativeCommandSources();

    @Test
    public void onlyTheServerConsoleIsTheConsole() {
        assertTrue(sources.console().isConsole());
        assertTrue(sources.consoleAsPlayer().isConsole());
        for (NativeCommandSource other : List.of(sources.function(), sources.functionAsPlayer(), sources.remoteConsole(),
                sources.commandBlock(), sources.commandBlockAsPlayer(), sources.player(), sources.playerFunction(),
                sources.playerAsEntity(), sources.playerAsOtherPlayer())) {
            assertFalse(other.isConsole());
        }
    }

    @Test
    public void onlyACommandThePlayerSentIsAPlayers() {
        assertTrue(sources.player().isPlayer());
        for (NativeCommandSource other : List.of(sources.console(), sources.consoleAsPlayer(), sources.function(),
                sources.functionAsPlayer(), sources.remoteConsole(), sources.commandBlock(), sources.commandBlockAsPlayer(),
                sources.playerFunction(), sources.playerAsEntity(), sources.playerAsOtherPlayer())) {
            assertFalse(other.isPlayer());
        }
    }
}
