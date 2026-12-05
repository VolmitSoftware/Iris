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

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Draws finished noise frames onto the explorer, placed and scaled for the view as it is now. */
final class NoiseFramePainter {
    private NoiseFramePainter() {
    }

    static void drawOutgoingFrame(Graphics2D canvas, FrameCrossfade crossfade, NoiseViewport viewport, int width,
                                  int renderHeight, boolean alwaysNearestNeighbour) {
        NoiseRenderCoordinator.Result outgoing = crossfade.outgoing();
        if (outgoing == null) {
            return;
        }
        Composite opaque = canvas.getComposite();
        canvas.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, crossfade.outgoingOpacity()));
        drawLatestFrame(canvas, outgoing, viewport, width, renderHeight, alwaysNearestNeighbour);
        canvas.setComposite(opaque);
    }

    // Moves and scales the last finished frame to the current view, so the map follows the mouse before the next frame lands.
    static void drawLatestFrame(Graphics2D canvas, NoiseRenderCoordinator.Result frame, NoiseViewport viewport, int width,
                                int renderHeight, boolean alwaysNearestNeighbour) {
        NoiseRenderCoordinator.Request request = frame.request();
        BufferedImage image = frame.image();
        NoiseViewport frameViewport = request.viewport();
        double frameScreenWidth = image.getWidth() * (double) request.sampleStep();
        double frameScreenHeight = image.getHeight() * (double) request.sampleStep();
        int left = (int) Math.round(viewport.screenX(frameViewport.worldX(0D, request.width()), width));
        int top = (int) Math.round(viewport.screenZ(frameViewport.worldZ(0D, request.height()), renderHeight));
        int right = (int) Math.round(viewport.screenX(frameViewport.worldX(frameScreenWidth, request.width()), width));
        int bottom = (int) Math.round(viewport.screenZ(frameViewport.worldZ(frameScreenHeight, request.height()), renderHeight));
        Object interpolation = request.sampleStep() == 1 || alwaysNearestNeighbour
                ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                : RenderingHints.VALUE_INTERPOLATION_BILINEAR;
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
        canvas.drawImage(image, left, top, right - left, bottom - top, null);
    }
}
