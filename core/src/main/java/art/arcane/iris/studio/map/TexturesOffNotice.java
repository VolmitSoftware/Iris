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

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Insets;

/**
 * Says block textures are off until the server owner accepts the client download: a strip under the toolbar that can be
 * dismissed into a status bar icon, which brings the strip back when clicked.
 */
final class TexturesOffNotice {
    private static final Color STRIP_BACKGROUND = new ThemeColor(0xFFF6DE, 0x3D3223);
    private static final Color STRIP_BORDER = new ThemeColor(0xFED277, 0x5E4D33);
    private static final String WARNING_ICON = "iris/icons/warning.svg";
    private static final String CLOSE_ICON = "iris/icons/close.svg";
    private static final int ICON_SIZE = 16;
    private static final String INDICATOR_TOOLTIP = "Block textures are off. Click for details.";

    private final boolean texturesOff = !MinecraftClientJar.isDownloadAccepted();
    private final JPanel strip = buildStrip();
    private final JComponent indicator = buildIndicator();

    TexturesOffNotice() {
        showStrip();
    }

    JComponent strip() {
        return strip;
    }

    JComponent indicator() {
        return indicator;
    }

    private void showStrip() {
        strip.setVisible(texturesOff);
        indicator.setVisible(false);
        revalidateWindow();
    }

    private void dismissStrip() {
        strip.setVisible(false);
        indicator.setVisible(texturesOff);
        revalidateWindow();
    }

    private void revalidateWindow() {
        strip.revalidate();
        indicator.revalidate();
    }

    private JPanel buildStrip() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        panel.setBackground(STRIP_BACKGROUND);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, STRIP_BORDER),
                StudioTheme.emptyBorder(4, 12, 4, 6)
        ));
        JLabel title = new JLabel(MinecraftClientJar.TEXTURES_OFF_TITLE, icon(WARNING_ICON), JLabel.LEADING);
        title.setIconTextGap(StudioTheme.scale(8));
        title.setFont(StudioTheme.boldFont());
        title.setForeground(StudioTheme.WARNING);
        JLabel howToEnable = new JLabel(MinecraftClientJar.TEXTURES_OFF_HOW_TO_ENABLE);
        howToEnable.setForeground(StudioTheme.TEXT);
        panel.add(title);
        panel.add(Box.createHorizontalStrut(StudioTheme.scale(8)));
        panel.add(howToEnable);
        panel.add(Box.createHorizontalGlue());
        panel.add(iconButton(CLOSE_ICON, "Dismiss", this::dismissStrip));
        return panel;
    }

    private JComponent buildIndicator() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(StudioTheme.PANEL_BACKGROUND);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, StudioTheme.SEPARATOR),
                StudioTheme.emptyBorder(0, 0, 0, 6)
        ));
        panel.add(iconButton(WARNING_ICON, INDICATOR_TOOLTIP, this::showStrip), BorderLayout.CENTER);
        return panel;
    }

    private static JButton iconButton(String iconPath, String tooltip, Runnable action) {
        JButton button = new JButton(icon(iconPath));
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.setMargin(new Insets(2, 2, 2, 2));
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.addActionListener(event -> action.run());
        return button;
    }

    private static FlatSVGIcon icon(String path) {
        return new FlatSVGIcon(path, ICON_SIZE, ICON_SIZE, TexturesOffNotice.class.getClassLoader());
    }
}
