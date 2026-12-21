package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Owned by one map window. Only publish the latest request, including across accepted hotloads. */
abstract class StudioInspector extends JPanel {
    protected final Supplier<Engine> engine;
    protected final JLabel status = new JLabel(" ");
    private Future<?> pending;
    private long revision;
    private final ExecutorService tasks = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());

    StudioInspector(Supplier<Engine> engine) {
        super(new BorderLayout(8, 8));
        this.engine = engine;
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        add(status, BorderLayout.SOUTH);
    }

    abstract void refresh();

    protected final <T> void compute(String message, Callable<T> read, Consumer<T> display) {
        cancel();
        long request = revision;
        status.setText(message);
        pending = tasks.submit(() -> {
            try {
                T value = read.call();
                SwingUtilities.invokeLater(() -> {
                    if (request == revision) display.accept(value);
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (request == revision) status.setText("Preview unavailable · " + error.getMessage());
                });
            }
        });
    }

    protected final void cancel() {
        revision++;
        if (pending != null) pending.cancel(true);
    }

    void close() {
        cancel();
        tasks.shutdownNow();
    }

    static JPanel row(Component... components) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 2));
        for (Component c : components) panel.add(c);
        return panel;
    }
}
