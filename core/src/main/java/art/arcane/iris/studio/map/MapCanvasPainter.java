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

import art.arcane.iris.studio.map.components.MapStyle;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.view.GuiMarker;
import art.arcane.volmlib.util.format.Form;

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Paints what the map canvas draws over its tiles: the grid, markers, keys, help, debug and notification cards. */
final class MapCanvasPainter {
    private static final Color MOB_COLOR = StudioTheme.ERROR;
    private static final Color GRID_MINOR = new Color(255, 255, 255, 18);
    private static final Color GRID_MAJOR = new Color(255, 255, 255, 38);
    private static final int CARD_PADDING = 12;
    private static final int RIVER_KEY_SWATCH = 12;
    private static final int RIVER_KEY_SWATCH_GAP = 8;
    private static final int HEIGHT_KEY_WIDTH = 244;
    private static final int ENTITY_DOT_RADIUS = 3;
    private static final double CHUNK_BLOCKS = 16D;
    private static final double REGION_BLOCKS = 512D;
    private static final double SMALLEST_GRID_PIXELS = 8D;
    private static final String NOTIFICATION_SEPARATOR = "  ·  ";
    private static final List<String> HELP_KEYS = List.of("Drag", "Wheel / + -", "\\", "Double-click", "Right-click",
            "Ctrl+Click", "Alt+Click", "Shift", "H", "Esc", "S", "B", "R", "F", "G", "E", "M", "1 to 0, P", "/");
    private static final List<String> HELP_DESCRIPTIONS = List.of(
            "Move the map",
            "Zoom in and out",
            "Reset zoom",
            "Show the palettes of that spot",
            "More actions for that spot",
            "Teleport there",
            "Open the biome file",
            "More details while hovering",
            "Highlight what is under the cursor",
            "Clear the highlight",
            "Terrain shading",
            "Region borders",
            "Redraw the map",
            "Follow your player",
            "Chunk and region grid",
            "Show entities",
            "Next view",
            "Pick a view",
            "Hide this help"
    );

    private MapCanvasPainter() {
    }

    static void drawGrid(Graphics2D canvas, MapProjection projection) {
        double chunkPixels = CHUNK_BLOCKS / projection.blocksPerPixel();
        if (chunkPixels >= SMALLEST_GRID_PIXELS) {
            canvas.setColor(GRID_MINOR);
            drawWorldGrid(canvas, projection, CHUNK_BLOCKS, chunkPixels);
        }
        canvas.setColor(GRID_MAJOR);
        double regionPixels = REGION_BLOCKS / projection.blocksPerPixel();
        if (regionPixels >= SMALLEST_GRID_PIXELS) {
            drawWorldGrid(canvas, projection, REGION_BLOCKS, regionPixels);
        }
    }

    /**
     * @param nearestTo the pointer to name the nearest entity for, or null to name none
     */
    static void drawMarkers(Graphics2D canvas, MapProjection projection, List<GuiMarker> players, List<GuiMarker> entities,
                            boolean entitiesVisible, Point nearestTo) {
        if (entitiesVisible) {
            canvas.setColor(MOB_COLOR);
            for (GuiMarker marker : entities) {
                int screenX = (int) Math.round(projection.screenX(marker.worldX()));
                int screenY = (int) Math.round(projection.screenZ(marker.worldZ()));
                fillDot(canvas, screenX, screenY, ENTITY_DOT_RADIUS);
            }
        }

        for (GuiMarker marker : players) {
            int screenX = (int) Math.round(projection.screenX(marker.worldX()));
            int screenY = (int) Math.round(projection.screenZ(marker.worldZ()));
            PlayerMarker.paint(canvas, screenX, screenY, marker);
        }
        if (entitiesVisible && nearestTo != null) {
            drawNearestEntity(canvas, projection, entities, nearestTo);
        }
    }

    static void drawRiverKey(Graphics2D canvas, int canvasWidth, int canvasHeight) {
        canvas.setFont(StudioTheme.smallFont());
        FontMetrics metrics = canvas.getFontMetrics();
        int padding = StudioTheme.scale(CARD_PADDING);
        int swatch = StudioTheme.scale(RIVER_KEY_SWATCH);
        int swatchGap = StudioTheme.scale(RIVER_KEY_SWATCH_GAP);
        int rowHeight = Math.max(swatch, metrics.getHeight());
        List<RiverKey.Row> rows = RiverKey.rows();
        int widestLabel = rows.stream().mapToInt(row -> metrics.stringWidth(row.label())).max().orElse(0);
        int width = padding * 2 + swatch + swatchGap + widestLabel;
        int height = padding * 2 + rowHeight * rows.size();
        int x = canvasWidth - width - padding;
        int y = canvasHeight - height - padding;
        StudioOverlay.drawCard(canvas, x, y, width, height);
        for (int index = 0; index < rows.size(); index++) {
            RiverKey.Row row = rows.get(index);
            int rowY = y + padding + index * rowHeight;
            canvas.setColor(new Color(row.color()));
            canvas.fillRect(x + padding, rowY + (rowHeight - swatch) / 2, swatch, swatch);
            canvas.setColor(StudioTheme.SECONDARY_TEXT);
            canvas.drawString(row.label(), x + padding + swatch + swatchGap,
                    rowY + (rowHeight - metrics.getHeight()) / 2 + metrics.getAscent());
        }
    }

    static void drawHeightKey(Graphics2D canvas, int canvasWidth, int canvasHeight, MapStyle.HeightRange range) {
        canvas.setFont(StudioTheme.smallFont());
        int padding = StudioTheme.scale(CARD_PADDING);
        int gradientHeight = StudioTheme.scale(14);
        int labelGap = StudioTheme.scale(4);
        int width = StudioTheme.scale(HEIGHT_KEY_WIDTH);
        int height = padding * 2 + gradientHeight + labelGap + canvas.getFontMetrics().getHeight();
        int x = canvasWidth - width - padding;
        int y = canvasHeight - height - padding;
        StudioOverlay.drawCard(canvas, x, y, width, height);
        int gradientX = x + padding;
        int gradientY = y + padding;
        int gradientWidth = width - padding * 2;
        double span = Math.max(1D, range.highest() - range.lowest());
        for (int pixel = 0; pixel < gradientWidth; pixel++) {
            double sampleHeight = range.lowest() + span * pixel / Math.max(1D, gradientWidth - 1D);
            canvas.setColor(new Color(MapTileRenderer.heightColor(sampleHeight, range)));
            canvas.drawLine(gradientX + pixel, gradientY, gradientX + pixel, gradientY + gradientHeight);
        }
        canvas.setColor(StudioTheme.SECONDARY_TEXT);
        int labelBaseline = gradientY + gradientHeight + labelGap + canvas.getFontMetrics().getAscent();
        String minimum = Integer.toString((int) Math.round(range.lowest()));
        String sea = "sea " + Math.round(range.seaLevel());
        String maximum = Integer.toString((int) Math.round(range.highest()));
        int minimumRight = gradientX + canvas.getFontMetrics().stringWidth(minimum);
        int maximumX = gradientX + gradientWidth - canvas.getFontMetrics().stringWidth(maximum);
        int seaWidth = canvas.getFontMetrics().stringWidth(sea);
        int seaX = gradientX + (int) Math.round(gradientWidth * (range.seaLevel() - range.lowest()) / span) - seaWidth / 2;
        canvas.drawString(minimum, gradientX, labelBaseline);
        if (seaX > minimumRight + labelGap && seaX + seaWidth < maximumX - labelGap) {
            canvas.drawString(sea, seaX, labelBaseline);
        }
        canvas.drawString(maximum, maximumX, labelBaseline);
    }

    static void drawHelp(Graphics2D canvas, int coveredLeftWidth) {
        canvas.setFont(StudioTheme.boldFont());
        int keyWidth = widest(canvas, HELP_KEYS);
        canvas.setFont(StudioTheme.font());
        int descriptionWidth = widest(canvas, HELP_DESCRIPTIONS);
        int padding = StudioTheme.scale(CARD_PADDING);
        int columnGap = StudioTheme.scale(18);
        int lineHeight = canvas.getFontMetrics().getHeight() + StudioTheme.scale(4);
        int width = keyWidth + columnGap + descriptionWidth + padding * 2;
        int height = HELP_KEYS.size() * lineHeight + padding * 2;
        int left = coveredLeftWidth + padding;
        StudioOverlay.drawCard(canvas, left, padding, width, height);
        for (int index = 0; index < HELP_KEYS.size(); index++) {
            int y = padding * 2 + canvas.getFontMetrics().getAscent() + index * lineHeight;
            canvas.setFont(StudioTheme.boldFont());
            canvas.setColor(StudioTheme.LINK);
            canvas.drawString(HELP_KEYS.get(index), left + padding, y);
            canvas.setFont(StudioTheme.font());
            canvas.setColor(StudioTheme.SECONDARY_TEXT);
            canvas.drawString(HELP_DESCRIPTIONS.get(index), left + padding + keyWidth + columnGap, y);
        }
    }

    static void drawDebug(Graphics2D canvas, int canvasWidth, int canvasHeight, int coveredLeftWidth, List<String> lines) {
        int padding = StudioTheme.scale(CARD_PADDING);
        drawCard(canvas, canvasWidth, canvasHeight, new Anchor(coveredLeftWidth + padding, canvasHeight - padding, 0D, 1D), lines);
    }

    static List<String> debugLines(VisionRenderController.Progress progress, VisionRenderController.Frame frame, int paintsPerSecond) {
        ArrayList<String> lines = new ArrayList<>();
        lines.add("Tiles " + progress.ready() + " / " + progress.total() + " drawn");
        lines.add("Render threads busy " + progress.activeWorkers());
        lines.add("Tile scale " + (frame == null ? "-" : Form.f(frame.renderBlocksPerPixel(), 0)) + " blocks/px");
        lines.add(paintsPerSecond + " paints per second");
        return lines;
    }

    static void drawNotifications(Graphics2D canvas, int canvasWidth, int canvasHeight, int coveredLeftWidth,
                                  Collection<String> messages) {
        if (messages.isEmpty()) {
            return;
        }
        String text = String.join(NOTIFICATION_SEPARATOR, messages);
        canvas.setFont(StudioTheme.font());
        int textWidth = canvas.getFontMetrics().stringWidth(text);
        int padding = StudioTheme.scale(CARD_PADDING);
        int width = textWidth + padding * 2;
        int height = canvas.getFontMetrics().getHeight() + padding;
        int x = coveredLeftWidth + (canvasWidth - coveredLeftWidth - width) / 2;
        int y = canvasHeight - height - StudioTheme.scale(16);
        StudioOverlay.drawCard(canvas, x, y, width, height);
        canvas.setColor(StudioTheme.TEXT);
        canvas.drawString(text, x + padding, y + padding / 2 + canvas.getFontMetrics().getAscent());
    }

    private static void drawWorldGrid(Graphics2D canvas, MapProjection projection, double blockSpacing, double pixelSpacing) {
        double firstX = Math.floor(projection.worldX(0D) / blockSpacing) * blockSpacing;
        double firstZ = Math.floor(projection.worldZ(0D) / blockSpacing) * blockSpacing;
        for (double screen = projection.screenX(firstX); screen <= projection.width(); screen += pixelSpacing) {
            int screenX = (int) Math.round(screen);
            canvas.drawLine(screenX, 0, screenX, projection.height());
        }
        for (double screen = projection.screenZ(firstZ); screen <= projection.height(); screen += pixelSpacing) {
            int screenY = (int) Math.round(screen);
            canvas.drawLine(0, screenY, projection.width(), screenY);
        }
    }

    private static void fillDot(Graphics2D canvas, int centerX, int centerY, int logicalRadius) {
        int radius = StudioTheme.scale(logicalRadius);
        canvas.fillOval(centerX - radius, centerY - radius, radius * 2, radius * 2);
    }

    private static void drawNearestEntity(Graphics2D canvas, MapProjection projection, List<GuiMarker> entities, Point point) {
        GuiMarker nearest = nearest(entities, projection.worldX(point.x), projection.worldZ(point.y));
        if (nearest == null) {
            return;
        }
        ArrayList<String> lines = new ArrayList<>();
        lines.add(nearest.label());
        lines.add("Position " + ((int) nearest.worldX()) + ", " + ((int) nearest.worldY()) + ", " + ((int) nearest.worldZ()));
        if (nearest.maxHealth() > 0D) {
            lines.add("Health " + Form.f(nearest.health(), 1) + " / " + Form.f(nearest.maxHealth(), 1));
        }
        int padding = StudioTheme.scale(CARD_PADDING);
        drawCard(canvas, projection.width(), projection.height(),
                new Anchor(projection.width() - padding, padding, 1D, 0D), lines);
    }

    private static GuiMarker nearest(List<GuiMarker> markers, double worldX, double worldZ) {
        GuiMarker nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (GuiMarker marker : markers) {
            double deltaX = marker.worldX() - worldX;
            double deltaZ = marker.worldZ() - worldZ;
            double distance = deltaX * deltaX + deltaZ * deltaZ;
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = marker;
            }
        }
        return nearest;
    }

    private static int widest(Graphics2D canvas, List<String> texts) {
        int widest = 0;
        for (String text : texts) {
            widest = Math.max(widest, canvas.getFontMetrics().stringWidth(text));
        }
        return widest;
    }

    private static void drawCard(Graphics2D canvas, int canvasWidth, int canvasHeight, Anchor anchor, List<String> lines) {
        canvas.setFont(StudioTheme.font());
        int lineHeight = canvas.getFontMetrics().getHeight();
        int width = 0;
        for (int index = 0; index < lines.size(); index++) {
            canvas.setFont(index == 0 ? StudioTheme.boldFont() : StudioTheme.font());
            width = Math.max(width, canvas.getFontMetrics().stringWidth(lines.get(index)));
        }
        int padding = StudioTheme.scale(CARD_PADDING);
        width += padding * 2;
        int height = lines.size() * lineHeight + padding * 2;
        int x = (int) Math.round(anchor.x() - width * anchor.pushX());
        int y = (int) Math.round(anchor.y() - height * anchor.pushY());
        x = Math.max(padding, Math.min(canvasWidth - width - padding, x));
        y = Math.max(padding, Math.min(canvasHeight - height - padding, y));
        StudioOverlay.drawCard(canvas, x, y, width, height);
        for (int index = 0; index < lines.size(); index++) {
            boolean title = index == 0;
            canvas.setFont(title ? StudioTheme.boldFont() : StudioTheme.font());
            canvas.setColor(title ? StudioTheme.TEXT : StudioTheme.SECONDARY_TEXT);
            canvas.drawString(lines.get(index), x + padding, y + padding + canvas.getFontMetrics().getAscent() + index * lineHeight);
        }
    }

    /**
     * Where a card goes: the point it hangs from, and how far of its own width and height it is pushed back from there.
     */
    private record Anchor(int x, int y, double pushX, double pushY) {
    }
}
