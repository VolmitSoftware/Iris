package art.arcane.iris.studio;

import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.localization.ProgressLaneStyle;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A command sender that keeps what it was told, by kind.
 */
final class RecordingFeedback implements ProgressFeedback {
    final List<String> messages = new CopyOnWriteArrayList<>();
    final List<String> infos = new CopyOnWriteArrayList<>();
    final List<String> errors = new CopyOnWriteArrayList<>();
    final List<ChatReport> reports = new CopyOnWriteArrayList<>();
    private final PlayerIdentity viewer;

    private RecordingFeedback(PlayerIdentity viewer) {
        this.viewer = viewer;
    }

    static RecordingFeedback player(PlayerIdentity viewer) {
        return new RecordingFeedback(viewer);
    }

    static RecordingFeedback console() {
        return new RecordingFeedback(null);
    }

    @Override
    public void sendMessage(String message) {
        messages.add(message);
    }

    @Override
    public void sendInfo(String message) {
        infos.add(message);
    }

    @Override
    public void sendSuccess(String message) {
        messages.add(message);
    }

    @Override
    public void sendWarning(String message) {
        messages.add(message);
    }

    @Override
    public void sendError(String message) {
        errors.add(message);
    }

    @Override
    public void sendReport(ChatReport report) {
        reports.add(report);
    }

    @Override
    public boolean isPlayer() {
        return viewer != null;
    }

    @Override
    public Optional<PlayerIdentity> viewer() {
        return Optional.ofNullable(viewer);
    }

    @Override
    public void sendAction(String action) {
    }

    @Override
    public void sendProgress(double percent, String label) {
    }

    @Override
    public boolean runOnViewerThread(Runnable update) {
        update.run();
        return true;
    }

    @Override
    public boolean runOnViewerThreadLater(Runnable update, int delayTicks, Runnable whenViewerGone) {
        update.run();
        return true;
    }

    @Override
    public boolean showsProgressLanes() {
        return false;
    }

    @Override
    public void showProgressLane(String laneId, String title, double progress, ProgressLaneStyle style, long staleMillis) {
    }

    @Override
    public void hideProgressLane(String laneId) {
    }

    @Override
    public void retireProgressLane(String laneId) {
    }
}
