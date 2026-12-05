package art.arcane.iris.localization;

import java.util.Optional;

/**
 * A feedback sink that can also show progress live. Only a player has a live view (the action bar and the progress
 * lanes); a console only gets chat lines, so callers check {@link #isPlayer()} and fall back to messages.
 */
public interface ProgressFeedback extends FeedbackSink {
    boolean isPlayer();

    Optional<PlayerIdentity> viewer();

    void sendAction(String action);

    void sendProgress(double percent, String label);

    /** Runs the update on the thread that owns the player's view; false when it could not be scheduled. */
    boolean runOnViewerThread(Runnable update);

    /**
     * Runs the update on the thread that owns the player's view after {@code delayTicks}, or {@code whenViewerGone}
     * instead when the player left first; false when neither could be scheduled.
     */
    boolean runOnViewerThreadLater(Runnable update, int delayTicks, Runnable whenViewerGone);

    /** Whether this feedback can show progress lanes at all: it needs a player and a platform that hosts them. */
    boolean showsProgressLanes();

    default void showProgressLane(String laneId, String title, double progress, long staleMillis) {
        showProgressLane(laneId, title, progress, ProgressLaneStyle.STEADY, staleMillis);
    }

    void showProgressLane(String laneId, String title, double progress, ProgressLaneStyle style, long staleMillis);

    void hideProgressLane(String laneId);

    /** Drops the lane of a player who is gone, without reaching the player. */
    void retireProgressLane(String laneId);
}
