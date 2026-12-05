package art.arcane.iris.localization;

/**
 * A feedback sink that can also show progress live. Only a player has a live view (the action bar and the progress
 * lanes); a console only gets chat lines, so callers check {@link #isPlayer()} and fall back to messages.
 */
public interface ProgressFeedback extends FeedbackSink {
    boolean isPlayer();

    void sendAction(String action);

    void sendProgress(double percent, String label);

    /** Runs the update on the thread that owns the player's view; false when it could not be scheduled. */
    boolean runOnViewerThread(Runnable update);

    void showProgressLane(String laneId, String title, double progress, long staleMillis);

    void hideProgressLane(String laneId);
}
