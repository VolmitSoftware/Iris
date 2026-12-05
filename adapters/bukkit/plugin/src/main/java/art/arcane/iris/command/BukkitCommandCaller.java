package art.arcane.iris.command;

import art.arcane.iris.command.action.CommandCaller;
import art.arcane.iris.command.action.ReplyTone;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;

import java.util.UUID;

/**
 * A Bukkit command sender as the shared command actions see it: replies are legacy-coloured chat lines, and replies
 * from background work run on the player's entity thread.
 */
final class BukkitCommandCaller implements CommandCaller {
    private final VolmitSender sender;
    private final UUID audience;

    BukkitCommandCaller(VolmitSender sender) {
        this.sender = sender;
        this.audience = LanguageAudience.current();
    }

    @Override
    public void reply(ReplyTone tone, MessageKey key, MessageArgument... arguments) {
        sender.sendMessage(color(tone) + IrisLanguage.text(key, arguments));
    }

    @Override
    public void deliver(Runnable reply) {
        Runnable localizedReply = () -> LanguageAudience.run(audience, reply);
        if (sender.isPlayer()) {
            Scheduler.runEntity(sender.player(), localizedReply);
            return;
        }
        localizedReply.run();
    }

    static LegacyChatColor color(ReplyTone tone) {
        return switch (tone) {
            case PROGRESS, INFO -> LegacyChatColor.GRAY;
            case SUCCESS -> LegacyChatColor.GREEN;
            case WARNING -> LegacyChatColor.YELLOW;
            case ERROR -> LegacyChatColor.RED;
        };
    }
}
