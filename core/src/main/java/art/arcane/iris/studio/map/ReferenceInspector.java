package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.PackReferences;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.function.Supplier;

final class ReferenceInspector extends StudioInspector {
    private final JTextField search = new JTextField(24);
    private final JCheckBox issues = new JCheckBox("Missing or unreadable");
    private final JList<String> files = new JList<>();
    private final JList<String> uses = new JList<>();
    private final JList<String> users = new JList<>();
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private PackReferences index;

    ReferenceInspector(Supplier<Engine> engine) {
        super(engine);
        add(row(new JLabel("Filter"), search, issues, StudioToolbar.button("Back", "Return to the previous file", () -> {
            if (!history.isEmpty()) select(history.pop());
        }), StudioToolbar.button("Rescan", "Read the pack files again", this::refresh)), BorderLayout.NORTH);
        var details = new JSplitPane(JSplitPane.VERTICAL_SPLIT, box("Used by", users), box("Uses", uses));
        details.setResizeWeight(.5);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, box("Pack resources", files), details);
        split.setDividerLocation(310);
        add(split);
        files.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) inspect(); });
        issues.addActionListener(e -> filter());
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { filter(); }
            public void removeUpdate(DocumentEvent e) { filter(); }
            public void changedUpdate(DocumentEvent e) { filter(); }
        });
        for (var list : java.util.List.of(users, uses)) {
            list.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent event) {
                    String key = files.getSelectedValue();
                    int i = list.getSelectedIndex();
                    if (event.getClickCount() != 2 || key == null || i < 0) return;
                    String next = list == users ? index.users(key).get(i).source() : index.uses(key).get(i).target();
                    if (index.resources().contains(next)) {
                        history.push(key);
                        select(next);
                    }
                }
            });
        }
    }

    private static JScrollPane box(String title, JList<String> list) {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane pane = StudioToolbar.scroll(list);
        pane.setBorder(BorderFactory.createTitledBorder(title));
        return pane;
    }

    @Override void refresh() {
        compute("Reading references…", () -> PackReferences.scan(engine.get().getData()), result -> {
            index = result;
            filter();
        });
    }

    private void select(String key) {
        issues.setSelected(false);
        search.setText("");
        filter();
        files.setSelectedValue(key, true);
    }

    private void filter() {
        if (index == null) return;
        String selected = files.getSelectedValue();
        String term = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
        files.setListData(index.resources().stream().filter(k -> k.toLowerCase(java.util.Locale.ROOT).contains(term))
                .filter(k -> !issues.isSelected() || index.problem(k) != null).toArray(String[]::new));
        if (selected != null) files.setSelectedValue(selected, true);
        if (files.isSelectionEmpty() && files.getModel().getSize() > 0) files.setSelectedIndex(0);
        inspect();
    }

    private void inspect() {
        String key = files.getSelectedValue();
        users.setListData(key == null ? new String[0] : index.users(key).stream()
                .map(l -> l.source() + "    ·    " + l.field()).toArray(String[]::new));
        uses.setListData(key == null ? new String[0] : index.uses(key).stream()
                .map(l -> (index.resources().contains(l.target()) ? "" : "Missing · ") + l.target() + "    ·    " + l.field()).toArray(String[]::new));
        var cycle = key == null ? java.util.List.<String>of() : index.cycle(key);
        String note = key == null ? "No matches" : index.problem(key) != null ? index.problem(key)
                : cycle.isEmpty() ? "Double-click a reference to follow it" : "Loop · " + String.join(" → ", cycle);
        status.setText(note);
        status.setToolTipText(note);
    }
}
