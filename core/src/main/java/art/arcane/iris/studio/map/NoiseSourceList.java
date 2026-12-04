/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.map;

import javax.swing.AbstractAction;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** The noise explorer's searchable source list: sources grouped under category headers that can't be selected. */
final class NoiseSourceList {
    private static final String FOCUS_RESULTS_ACTION = "focus-results";
    private static final int NO_ROW = -1;

    private final DefaultListModel<Row> model = new DefaultListModel<>();
    private final JList<Row> list = new JList<>(model);
    private final JTextField searchField = new JTextField();
    private final Consumer<NoiseSource> onSelect;
    private final Runnable onSearchChanged;
    private int lastSourceRow = NO_ROW;

    NoiseSourceList(Consumer<NoiseSource> onSelect, Runnable onSearchChanged) {
        this.onSelect = onSelect;
        this.onSearchChanged = onSearchChanged;
    }

    JComponent sidebar(JComponent footer) {
        JPanel sidebar = new JPanel(new BorderLayout());
        StudioToolbar.makeSearchField(searchField, "Search noise...");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                onSearchChanged.run();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                onSearchChanged.run();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                onSearchChanged.run();
            }
        });
        // Down or Enter in the search box jumps to the results, so the list can be searched without the mouse.
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), FOCUS_RESULTS_ACTION);
        searchField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), FOCUS_RESULTS_ACTION);
        searchField.getActionMap().put(FOCUS_RESULTS_ACTION, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                focusFirstSource();
            }
        });

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new RowRenderer());
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                onSelectionChanged();
            }
        });

        sidebar.add(StudioToolbar.padded(searchField, 8, 8, 8, 8), BorderLayout.NORTH);
        sidebar.add(StudioToolbar.scroll(list), BorderLayout.CENTER);
        sidebar.add(StudioToolbar.padded(footer, 6, 12, 8, 12), BorderLayout.SOUTH);
        return sidebar;
    }

    void show(List<NoiseSource> fixedSources, List<NoiseSource> packSources, String selectedId) {
        String filter = searchField.getText().trim().toLowerCase(Locale.ROOT);
        model.clear();
        for (NoiseCategory category : NoiseCategory.values()) {
            List<NoiseSource> matching = new ArrayList<>();
            addMatchingSources(matching, fixedSources, category, filter);
            addMatchingSources(matching, packSources, category, filter);
            if (matching.isEmpty()) {
                continue;
            }
            model.addElement(new Row(category.label(), null));
            for (NoiseSource source : matching) {
                model.addElement(new Row(source.text(), source));
            }
        }
        if (selectedId != null) {
            select(selectedId);
        }
    }

    boolean select(String sourceId) {
        for (int index = 0; index < model.size(); index++) {
            Row row = model.get(index);
            if (row.source() != null && row.source().id().equals(sourceId)) {
                list.setSelectedIndex(index);
                list.ensureIndexIsVisible(index);
                return true;
            }
        }
        return false;
    }

    void clearSelection() {
        list.clearSelection();
    }

    private void onSelectionChanged() {
        if (skipHeaderRow()) {
            return;
        }
        Row row = list.getSelectedValue();
        lastSourceRow = list.getSelectedIndex();
        if (row != null && row.source() != null) {
            onSelect.accept(row.source());
        }
    }

    private static void addMatchingSources(List<NoiseSource> destination, List<NoiseSource> sources,
                                           NoiseCategory category, String filter) {
        for (NoiseSource source : sources) {
            if (source.category() != category) {
                continue;
            }
            String searchable = (source.text() + " " + source.rawName()).toLowerCase(Locale.ROOT);
            if (filter.isEmpty() || searchable.contains(filter)) {
                destination.add(source);
            }
        }
    }

    // Header rows can't be chosen, so moving onto one with the arrow keys carries on to the next real source.
    private boolean skipHeaderRow() {
        int row = list.getSelectedIndex();
        if (row < 0 || model.get(row).source() != null) {
            return false;
        }
        int step = row >= lastSourceRow ? 1 : -1;
        int next = nextSourceRow(row, step);
        if (next < 0) {
            next = nextSourceRow(row, -step);
        }
        if (next < 0) {
            list.clearSelection();
        } else {
            list.setSelectedIndex(next);
            list.ensureIndexIsVisible(next);
        }
        return true;
    }

    private int nextSourceRow(int from, int step) {
        for (int row = from + step; row >= 0 && row < model.size(); row += step) {
            if (model.get(row).source() != null) {
                return row;
            }
        }
        return NO_ROW;
    }

    private void focusFirstSource() {
        int row = list.getSelectedIndex() >= 0 ? list.getSelectedIndex() : nextSourceRow(NO_ROW, 1);
        if (row < 0) {
            return;
        }
        list.setSelectedIndex(row);
        list.ensureIndexIsVisible(row);
        list.requestFocusInWindow();
    }

    /** A category header when source is null, otherwise a selectable source. */
    private record Row(String text, NoiseSource source) {
    }

    private static final class RowRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean selected, boolean focus) {
            Row row = (Row) value;
            boolean header = row.source() == null;
            super.getListCellRendererComponent(list, header ? row.text().toUpperCase(Locale.ROOT) : row.text(), index,
                    selected && !header, false);
            if (header) {
                setFont(StudioTheme.sectionFont());
                setForeground(StudioTheme.MUTED_TEXT);
                setBorder(StudioTheme.emptyBorder(12, 12, 4, 12));
            } else {
                setFont(StudioTheme.font());
                setBorder(StudioTheme.emptyBorder(3, 20, 3, 12));
            }
            setHorizontalAlignment(SwingConstants.LEFT);
            return this;
        }
    }
}
