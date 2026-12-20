package art.arcane.iris.structure;

import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import org.junit.Test;

import static org.mockito.Mockito.*;

public class ImportFeedTest {
    @Test
    public void examplesAndProgressStayBounded() {
        VolmitSender player = mock(VolmitSender.class);
        when(player.isPlayer()).thenReturn(true);
        ImportFeed feed = new ImportFeed(player);
        for (int i = 0; i < 7; i++) {
            feed.problem("failed " + i);
        }
        feed.progress(1, 2, "working");
        feed.progress(2, 2, "done");
        feed.finish("7 failed");
        verify(player).sendAction("working");
        verify(player, never()).sendAction("done");
        verify(player).sendMessage("failed 4");
        verify(player, never()).sendMessage("failed 5");
        verify(player).sendMessage("+2 more in the server log.");
        verify(player).sendMessage("7 failed");
    }
}
