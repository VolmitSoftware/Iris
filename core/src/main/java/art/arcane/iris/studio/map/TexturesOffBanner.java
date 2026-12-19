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

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;

/**
 * The strip under the toolbar that says block textures are off until the server owner accepts the client download.
 */
final class TexturesOffBanner extends JPanel {
    private static final long serialVersionUID = -4170858398813625934L;
    private static final Color BACKGROUND = new ThemeColor(0xFFF6DE, 0x3D3223);
    private static final Color BORDER = new ThemeColor(0xFED277, 0x5E4D33);

    TexturesOffBanner() {
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                StudioTheme.emptyBorder(6, 12, 6, 12)
        ));
        JLabel title = new JLabel(MinecraftClientJar.TEXTURES_OFF_TITLE);
        title.setFont(StudioTheme.boldFont());
        title.setForeground(StudioTheme.WARNING);
        JLabel howToEnable = new JLabel(MinecraftClientJar.TEXTURES_OFF_HOW_TO_ENABLE);
        howToEnable.setForeground(StudioTheme.TEXT);
        add(title);
        add(Box.createHorizontalStrut(StudioTheme.scale(8)));
        add(howToEnable);
        add(Box.createHorizontalGlue());
        setVisible(!MinecraftClientJar.isDownloadAccepted());
    }
}
