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

import art.arcane.iris.studio.map.components.MapLabels;
import art.arcane.iris.studio.map.components.MapStyle;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.util.function.Consumer;

/** The map canvas's context menu entries that highlight or stop highlighting what is under the cursor. */
final class MapHighlightMenu {
    private MapHighlightMenu() {
    }

    static void addHighlightItems(JPopupMenu menu, VisionRenderController.TilePixel pixel, MapStyle.Highlight current,
                                  Consumer<MapLabels.Label> toggle, Runnable clear) {
        MapLabels.Label subject = pixel == null ? null : pixel.subject();
        MapLabels.Label region = pixel == null ? null : pixel.region();
        if (subject != null) {
            menu.add(menuItem(highlightText(subject, current), () -> toggle.accept(subject)));
        }
        if (region != null && subject != null && subject.kind() != MapLabels.Kind.REGION) {
            menu.add(menuItem(highlightText(region, current), () -> toggle.accept(region)));
        }
        if (current != null) {
            menu.add(menuItem("Clear highlight", clear));
        }
        if (menu.getComponentCount() > 0) {
            menu.addSeparator();
        }
    }

    static JMenuItem menuItem(String text, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(event -> action.run());
        return item;
    }

    private static String highlightText(MapLabels.Label label, MapStyle.Highlight current) {
        boolean highlighted = current != null && current.kind() == label.kind() && current.key().equals(label.key());
        String kind = label.kind() == MapLabels.Kind.REGION ? "region " : "";
        return (highlighted ? "Stop highlighting " : "Highlight ") + kind + label.name();
    }
}
