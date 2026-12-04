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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** Paints what the noise explorer draws around its frames: the empty grid, the centre crosshair and the colour legend. */
final class NoiseExplorerOverlay {
    private static final Color GRID = new Color(255, 255, 255, 12);
    private static final Color CROSSHAIR = new Color(255, 255, 255, 125);
    private static final int GRID_SPACING_PIXELS = 48;
    private static final int LEGEND_WIDTH = 190;

    private NoiseExplorerOverlay() {
    }

    static void drawEmptyState(Graphics2D canvas, int width, int height) {
        canvas.setColor(StudioTheme.EDITOR_BACKGROUND);
        canvas.fillRect(0, 0, width, height);
        canvas.setColor(GRID);
        for (int x = 0; x < width; x += GRID_SPACING_PIXELS) {
            canvas.drawLine(x, 0, x, height);
        }
        for (int y = 0; y < height; y += GRID_SPACING_PIXELS) {
            canvas.drawLine(0, y, width, y);
        }
    }

    static void drawCrosshair(Graphics2D canvas, int width, int height) {
        int centerX = width / 2;
        int centerZ = height / 2;
        canvas.setColor(CROSSHAIR);
        canvas.setStroke(new BasicStroke(1F));
        int armLength = StudioTheme.scale(8);
        canvas.drawLine(centerX - armLength, centerZ, centerX + armLength, centerZ);
        canvas.drawLine(centerX, centerZ - armLength, centerX, centerZ + armLength);
    }

    static void drawLegend(Graphics2D canvas, int width, NoiseColorScale colorScale) {
        canvas.setFont(StudioTheme.smallFont());
        String minimum = NoiseExplorerText.formatNumber(colorScale.minimum());
        String maximum = NoiseExplorerText.formatNumber(colorScale.maximum());
        String label = colorScale.label();
        int padding = StudioTheme.scale(9);
        int labelGap = StudioTheme.scale(12);
        int gradientHeight = StudioTheme.scale(8);
        int textWidth = canvas.getFontMetrics().stringWidth(minimum) + canvas.getFontMetrics().stringWidth(label)
                + canvas.getFontMetrics().stringWidth(maximum) + labelGap * 2;
        int legendWidth = Math.max(StudioTheme.scale(LEGEND_WIDTH), textWidth + padding * 2);
        int legendHeight = padding * 2 + gradientHeight + StudioTheme.scale(4) + canvas.getFontMetrics().getHeight();
        int legendX = Math.max(StudioTheme.scale(10), width - legendWidth - StudioTheme.scale(12));
        int legendY = StudioTheme.scale(12);
        canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        StudioOverlay.drawCard(canvas, legendX, legendY, legendWidth, legendHeight);
        int gradientX = legendX + padding;
        int gradientY = legendY + padding;
        int gradientWidth = legendWidth - padding * 2;
        for (int x = 0; x < gradientWidth; x++) {
            double normalized = x / (double) Math.max(1, gradientWidth - 1);
            canvas.setColor(colorScale.displayColorNormalized(normalized));
            canvas.drawLine(gradientX + x, gradientY, gradientX + x, gradientY + gradientHeight);
        }
        int baseline = gradientY + gradientHeight + StudioTheme.scale(4) + canvas.getFontMetrics().getAscent();
        canvas.setColor(StudioTheme.TEXT);
        canvas.drawString(minimum, gradientX, baseline);
        canvas.drawString(maximum, gradientX + gradientWidth - canvas.getFontMetrics().stringWidth(maximum), baseline);
        int labelWidth = canvas.getFontMetrics().stringWidth(label);
        canvas.drawString(label, legendX + (legendWidth - labelWidth) / 2, baseline);
    }
}
