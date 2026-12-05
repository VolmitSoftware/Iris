package art.arcane.iris.command.action;

/**
 * What kind of answer a reply is. Each platform keeps its own chat style for a tone, so a shared command names the
 * tone and the platform picks the colour and sound.
 */
public enum ReplyTone {
    /** A quiet status line while background work runs. */
    PROGRESS,
    /** Acknowledges that the command was accepted and is under way. */
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}
