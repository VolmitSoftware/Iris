package art.arcane.iris.command.action;

import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;

/**
 * The player or console that ran a command, as the shared command actions see it.
 */
public interface CommandCaller {
    /**
     * Answers the caller from the thread the command runs on, in the caller's language.
     */
    void reply(ReplyTone tone, MessageKey key, MessageArgument... arguments);

    /**
     * Runs {@code reply} on the thread that may answer the caller, in the caller's language. Background work answers
     * through this.
     */
    void deliver(Runnable reply);
}
