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

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * The map canvas's tiles composed into one picture, recomposed only when the tiles or the view changed. The display
 * server gets one finished picture per paint: handing it every tile separately made the map lag.
 */
final class MapTileLayer {
    private static final Color TILE_EMPTY_A = new ThemeColor(0xF0F1F3, 0x232427);
    private static final Color TILE_EMPTY_B = new ThemeColor(0xEBECEF, 0x26272B);

    private BufferedImage image;
    private boolean stale = true;

    void invalidate() {
        stale = true;
    }

    BufferedImage current(MapProjection projection, VisionRenderController controller, VisionRenderController.Frame frame,
                          MapStyle style) {
        int width = Math.max(1, projection.width());
        int height = Math.max(1, projection.height());
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            image.setAccelerationPriority(0F);
            stale = true;
        }
        if (stale) {
            Graphics2D layer = image.createGraphics();
            try {
                compose(layer, projection, controller, frame, style);
            } finally {
                layer.dispose();
            }
            stale = false;
        }
        return image;
    }

    private static void compose(Graphics2D canvas, MapProjection projection, VisionRenderController controller,
                                VisionRenderController.Frame frame, MapStyle style) {
        canvas.setColor(StudioTheme.EDITOR_BACKGROUND);
        canvas.fillRect(0, 0, projection.width(), projection.height());
        if (frame == null) {
            return;
        }
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        double frameTileSpan = VisionRenderController.TILE_PIXELS * frame.renderBlocksPerPixel();
        for (VisionRenderController.VisibleTile tile : frame.tiles()) {
            double worldX = tile.tileX() * frameTileSpan;
            double worldZ = tile.tileZ() * frameTileSpan;
            int screenX = (int) Math.round(projection.screenX(worldX));
            int screenY = (int) Math.round(projection.screenZ(worldZ));
            int tileWidth = Math.max(1, (int) Math.round(projection.screenX(worldX + frameTileSpan)) - screenX);
            int tileHeight = Math.max(1, (int) Math.round(projection.screenZ(worldZ + frameTileSpan)) - screenY);
            ScreenTile screenTile = new ScreenTile(screenX, screenY, tileWidth, tileHeight);
            if (tile.tile() != null) {
                canvas.drawImage(tile.tile().image(style), screenX, screenY, tileWidth, tileHeight, null);
                if (!tile.provisional()) {
                    continue;
                }
            } else {
                canvas.setColor(((tile.tileX() ^ tile.tileZ()) & 1L) == 0L ? TILE_EMPTY_A : TILE_EMPTY_B);
                canvas.fillRect(screenX, screenY, tileWidth, tileHeight);
            }
            drawFallback(canvas, controller.fallback(frame, tile), style, screenTile);
        }
    }

    private static void drawFallback(Graphics2D canvas, VisionRenderController.Fallback fallback, MapStyle style,
                                     ScreenTile screenTile) {
        if (fallback == null) {
            return;
        }
        for (VisionRenderController.FallbackPiece piece : fallback.pieces()) {
            int left = screenTile.x() + (int) Math.round(piece.offsetX() * screenTile.width());
            int top = screenTile.y() + (int) Math.round(piece.offsetZ() * screenTile.height());
            int right = screenTile.x() + (int) Math.round((piece.offsetX() + piece.size()) * screenTile.width());
            int bottom = screenTile.y() + (int) Math.round((piece.offsetZ() + piece.size()) * screenTile.height());
            canvas.drawImage(piece.tile().image(style), left, top, right, bottom,
                    piece.sourceX(), piece.sourceZ(), piece.sourceX() + piece.sourceSize(), piece.sourceZ() + piece.sourceSize(), null);
        }
    }

    private record ScreenTile(int x, int y, int width, int height) {
    }
}
