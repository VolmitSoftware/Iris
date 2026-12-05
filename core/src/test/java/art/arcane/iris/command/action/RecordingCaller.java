package art.arcane.iris.command.action;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;

import java.util.ArrayList;
import java.util.List;

final class RecordingCaller implements CommandCaller {
    final List<String> replies = new ArrayList<>();
    int deliveries;

    @Override
    public void reply(ReplyTone tone, MessageKey key, MessageArgument... arguments) {
        replies.add(tone + " " + IrisLanguage.plain(key, arguments));
    }

    @Override
    public void deliver(Runnable reply) {
        deliveries++;
        reply.run();
    }
}
