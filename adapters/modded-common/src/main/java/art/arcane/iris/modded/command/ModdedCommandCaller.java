package art.arcane.iris.modded.command;

import art.arcane.iris.command.action.CommandCaller;
import art.arcane.iris.command.action.ReplyTone;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;

import java.util.UUID;

/**
 * A Brigadier command source as the shared command actions see it: replies are plain chat lines with the Iris
 * success and failure styling, and replies from background work run on the server thread.
 */
final class ModdedCommandCaller implements CommandCaller {
    private final NativeCommandSource source;
    private final NativeModdedServer server;
    private final UUID audience;

    ModdedCommandCaller(NativeCommandSource source) {
        this.source = source;
        this.server = source.server();
        this.audience = source.playerId();
    }

    @Override
    public void reply(ReplyTone tone, MessageKey key, MessageArgument... arguments) {
        String message = IrisLanguage.plain(key, arguments);
        switch (tone) {
            case PROGRESS -> ModdedCommandFeedback.send(source, NativeCommandText.literal(message).withStyle(NativeCommandText.Format.GRAY));
            case INFO, SUCCESS -> ModdedCommandFeedback.ok(source, message);
            case WARNING, ERROR -> ModdedCommandFeedback.fail(source, message);
        }
    }

    @Override
    public void deliver(Runnable reply) {
        server.execute(() -> LanguageAudience.run(audience, reply));
    }
}
