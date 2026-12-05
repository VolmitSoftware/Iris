package art.arcane.iris.studio.map;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.TextKey;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/** Builds the themed form rows, sections and input widgets of the image-map studio editor. */
final class ImageMapWidgets {
    private ImageMapWidgets() {
    }

    static JPanel form() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        return panel;
    }

    static void addRow(JPanel panel, int row, TextKey key, Component component) {
        int rowGap = StudioTheme.scale(3);
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(rowGap, 0, rowGap, StudioTheme.scale(8));
        panel.add(label(key), labelConstraints);

        GridBagConstraints componentConstraints = new GridBagConstraints();
        componentConstraints.gridx = 1;
        componentConstraints.gridy = row;
        componentConstraints.weightx = 1D;
        componentConstraints.fill = GridBagConstraints.HORIZONTAL;
        componentConstraints.insets = new Insets(rowGap, 0, rowGap, 0);
        panel.add(component, componentConstraints);
    }

    static JPanel section(TextKey title, Component content) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createLineBorder(StudioTheme.CONTROL_BORDER));
        JLabel heading = new JLabel(text(title));
        heading.setFont(StudioTheme.sectionFont());
        heading.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, StudioTheme.CONTROL_BORDER),
                StudioTheme.emptyBorder(7, 9, 7, 9)
        ));
        panel.add(heading, BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.setBorder(StudioTheme.emptyBorder(8, 9, 9, 9));
        body.add(content, BorderLayout.CENTER);
        panel.add(body, BorderLayout.CENTER);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height + StudioTheme.scale(300)));
        return panel;
    }

    static JPanel single(Component component) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    static JLabel label(TextKey key) {
        JLabel label = new JLabel(text(key));
        label.setForeground(StudioTheme.SECONDARY_TEXT);
        label.setFont(StudioTheme.smallFont());
        return label;
    }

    static JButton button(TextKey key) {
        JButton button = new JButton(text(key));
        button.setFocusable(false);
        return button;
    }

    static JTextField field(String value) {
        return new JTextField(value);
    }

    static JTextArea area(int rows) {
        JTextArea area = new JTextArea(rows, 20);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(StudioTheme.emptyBorder(6, 7, 6, 7));
        return area;
    }

    static JCheckBox check() {
        JCheckBox check = new JCheckBox();
        check.setOpaque(false);
        check.setFocusable(false);
        return check;
    }

    static JCheckBox selectedCheck() {
        JCheckBox check = check();
        check.setSelected(true);
        return check;
    }

    static <T> JComboBox<T> combo(T[] values) {
        JComboBox<T> combo = new JComboBox<>(values);
        combo.setFocusable(false);
        return combo;
    }

    private static String text(TextKey key) {
        return IrisLanguage.plain(key);
    }
}
