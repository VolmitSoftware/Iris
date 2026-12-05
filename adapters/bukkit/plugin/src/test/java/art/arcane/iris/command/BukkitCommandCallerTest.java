package art.arcane.iris.command;

import art.arcane.iris.command.action.ReplyTone;
import art.arcane.iris.localization.IrisMessages;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import org.junit.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class BukkitCommandCallerTest {
    @Test
    public void eachToneKeepsItsLegacyChatColour() {
        assertEquals(LegacyChatColor.GRAY, BukkitCommandCaller.color(ReplyTone.PROGRESS));
        assertEquals(LegacyChatColor.GRAY, BukkitCommandCaller.color(ReplyTone.INFO));
        assertEquals(LegacyChatColor.GREEN, BukkitCommandCaller.color(ReplyTone.SUCCESS));
        assertEquals(LegacyChatColor.YELLOW, BukkitCommandCaller.color(ReplyTone.WARNING));
        assertEquals(LegacyChatColor.RED, BukkitCommandCaller.color(ReplyTone.ERROR));
    }

    @Test
    public void aReplyIsOneColouredChatLine() {
        VolmitSender sender = mock(VolmitSender.class);

        new BukkitCommandCaller(sender).reply(ReplyTone.SUCCESS, IrisMessages.COMMAND_RELOAD_SUCCESS,
                MessageArgument.trusted("locale", "en_US"));

        verify(sender).sendMessage(LegacyChatColor.GREEN + "Hotloaded settings and locale en_US.");
    }

    @Test
    public void aConsoleDeliveryRunsInlineInTheLanguageOfTheCommand() {
        UUID player = UUID.randomUUID();
        AtomicReference<UUID> deliveredAudience = new AtomicReference<>();
        BukkitCommandCaller caller;
        try (LanguageAudience.Scope _ = LanguageAudience.open(player)) {
            caller = new BukkitCommandCaller(mock(VolmitSender.class));
        }

        caller.deliver(() -> deliveredAudience.set(LanguageAudience.current()));

        assertEquals(player, deliveredAudience.get());
    }
}
