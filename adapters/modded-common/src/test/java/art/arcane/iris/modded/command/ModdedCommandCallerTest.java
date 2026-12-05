package art.arcane.iris.modded.command;

import art.arcane.iris.command.action.ReplyTone;
import art.arcane.iris.localization.IrisMessages;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import org.junit.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedCommandCallerTest {
    @Test
    public void warningsAndErrorsAreFailures() {
        NativeCommandSource source = mock(NativeCommandSource.class);
        ModdedCommandCaller caller = new ModdedCommandCaller(source);

        caller.reply(ReplyTone.WARNING, IrisMessages.COMMAND_RELOAD_FAILED,
                MessageArgument.untrusted("locale", "xx_XX"), MessageArgument.trusted("activeLocale", "en_US"));
        caller.reply(ReplyTone.ERROR, IrisMessages.COMMAND_RELOAD_FAILED,
                MessageArgument.untrusted("locale", "xx_XX"), MessageArgument.trusted("activeLocale", "en_US"));

        verify(source, times(2)).sendFailure(any());
        verify(source, never()).sendSuccess(any(), anyBoolean());
    }

    @Test
    public void progressInfoAndSuccessAreSuccessLines() {
        NativeCommandSource source = mock(NativeCommandSource.class);
        ModdedCommandCaller caller = new ModdedCommandCaller(source);

        for (ReplyTone tone : new ReplyTone[]{ReplyTone.PROGRESS, ReplyTone.INFO, ReplyTone.SUCCESS}) {
            caller.reply(tone, IrisMessages.COMMAND_RELOAD_SUCCESS, MessageArgument.trusted("locale", "en_US"));
        }

        verify(source, times(3)).sendSuccess(any(), anyBoolean());
        verify(source, never()).sendFailure(any());
    }

    @Test
    public void aDeliveryRunsOnTheServerInThePlayersLanguage() {
        UUID player = UUID.randomUUID();
        NativeCommandSource source = mock(NativeCommandSource.class);
        NativeModdedServer server = mock(NativeModdedServer.class);
        when(source.server()).thenReturn(server);
        when(source.playerId()).thenReturn(player);
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        }).when(server).execute(any());
        AtomicReference<UUID> deliveredAudience = new AtomicReference<>();

        new ModdedCommandCaller(source).deliver(() -> deliveredAudience.set(LanguageAudience.current()));

        assertEquals(player, deliveredAudience.get());
    }
}
