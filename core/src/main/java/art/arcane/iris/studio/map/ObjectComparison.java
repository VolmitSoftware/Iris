package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;

import javax.swing.*;
import java.awt.*;
import java.util.UUID;
import java.util.function.Supplier;

/** Both sides use the regular explorer, including its seed controls, block picking and hotload listener. */
final class ObjectComparison extends StudioInspector {
    private final ObjectExplorer files;
    private final ObjectExplorer recipes;
    private boolean opened;

    ObjectComparison(Supplier<Engine> engine, UUID worldId) {
        super(engine);
        files = new ObjectExplorer(engine.get(), worldId, new PackObjectSource());
        recipes = new ObjectExplorer(engine.get(), worldId, new ProceduralObjectSource());
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, side("Objects", files), side("Procedural", recipes));
        split.setResizeWeight(.5);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(.5));
        add(split);
        status.setText("Each camera fits its own object. Compare dimensions in Details. Drag the dividers to resize.");
    }

    private static JComponent side(String title, ObjectExplorer explorer) {
        var tabs = new JTabbedPane();
        tabs.addTab(title, explorer.browser());
        tabs.addTab("Details", explorer.overview());
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, explorer.view(), tabs);
        split.setResizeWeight(.7);
        split.setDividerLocation(StudioTheme.scale(380));
        split.setMinimumSize(StudioTheme.scaledSize(280, 250));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(split);
        panel.add(explorer.statusBar(), BorderLayout.SOUTH);
        return panel;
    }

    @Override void refresh() {
        if (opened) return;
        opened = true;
        files.open();
        recipes.open();
    }

    @Override void close() {
        files.close();
        recipes.close();
        super.close();
    }
}
