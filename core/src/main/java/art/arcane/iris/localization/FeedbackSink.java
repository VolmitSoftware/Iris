package art.arcane.iris.localization;

/**
 * Where an operation tells whoever asked for it what happened. The text arrives already localized and coloured; the
 * sink only decides how a player or the console shows it.
 */
public interface FeedbackSink {
    void sendMessage(String message);

    void sendInfo(String message);

    void sendSuccess(String message);

    void sendWarning(String message);

    void sendError(String message);

    void sendReport(ChatReport report);
}
