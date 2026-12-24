package art.arcane.iris.studio.view;

import art.arcane.iris.generation.runtime.Engine;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.function.Supplier;

/** The map state belongs to the job. Closing this page never interrupts generation. */
public final class PregenStudioPage extends JPanel {
    private final Supplier<Engine> engine;
    private final Timer watch = new Timer(500, event -> followJob());
    private PregeneratorJob job;
    private PregenRenderer renderer;
    private boolean finalSnapshot;

    public PregenStudioPage(Supplier<Engine> engine) {
        super(new BorderLayout());
        this.engine = engine;
        add(new JLabel("No pregeneration running for this world", SwingConstants.CENTER));
    }

    public void setActive(boolean active) {
        if (active) {
            followJob();
            watch.start();
        } else {
            watch.stop();
            if (renderer != null) renderer.setRenderingEnabled(false);
        }
    }

    private void followJob() {
        var current = PregeneratorJob.getInstance();
        if (current == null || !current.belongsTo(engine.get())) {
            // Keep the final map and counts visible until a new job replaces them.
            if (renderer != null && !finalSnapshot) {
                renderer.refresh();
                if (job.isPainting()) return;
                renderer.setRenderingEnabled(false);
                finalSnapshot = true;
            }
            return;
        }
        if (current != job) {
            release();
            renderer = new PregenRenderer(current, current::togglePause, true);
            finalSnapshot = false;
            job = current;
            job.attach(renderer);
            removeAll();
            add(renderer);
            revalidate();
            repaint();
        }
        if (!renderer.isVisibleFrame()) renderer.setRenderingEnabled(true);
    }

    // The root pane also binds P (Palettes), G (grid), R (reset) and zoom.
    public boolean handleShortcut(KeyStroke key) {
        if (renderer == null) return false;
        if (key.getKeyCode() == KeyEvent.VK_P) return true; // Pause fires on release.
        Object name = renderer.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);
        if (name == null) return false;
        renderer.getActionMap().get(name).actionPerformed(new ActionEvent(renderer, ActionEvent.ACTION_PERFORMED, name.toString()));
        return true;
    }

    private void release() {
        if (renderer == null) return;
        job.detach(renderer);
        renderer.close();
        renderer = null;
        job = null;
    }

    public void close() {
        watch.stop();
        release();
        removeAll();
    }
}
