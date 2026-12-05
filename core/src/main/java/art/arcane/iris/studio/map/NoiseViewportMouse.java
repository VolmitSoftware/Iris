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

import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/** Turns drags and wheel turns over the flat noise view into pans and zooms, and remembers where the pointer is. */
final class NoiseViewportMouse extends MouseAdapter {
    private static final double WHEEL_ZOOM_EXPONENT = 0.08D;

    private final Listener listener;
    private Point pointer;
    private Point dragPoint;

    NoiseViewportMouse(Listener listener) {
        this.listener = listener;
    }

    Point pointer() {
        return pointer;
    }

    @Override
    public void mousePressed(MouseEvent event) {
        listener.pressed();
        dragPoint = event.getPoint();
        pointer = event.getPoint();
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        boolean wasDragging = dragPoint != null;
        dragPoint = null;
        if (wasDragging) {
            listener.redrawNeeded();
        }
    }

    @Override
    public void mouseDragged(MouseEvent event) {
        Point nextPoint = event.getPoint();
        pointer = nextPoint;
        if (dragPoint == null) {
            return;
        }
        double deltaX = nextPoint.getX() - dragPoint.getX();
        double deltaZ = nextPoint.getY() - dragPoint.getY();
        listener.panned(deltaX, deltaZ);
        dragPoint = nextPoint;
        listener.redrawNeeded();
    }

    @Override
    public void mouseMoved(MouseEvent event) {
        pointer = event.getPoint();
        listener.pointerMoved();
    }

    @Override
    public void mouseExited(MouseEvent event) {
        pointer = null;
        listener.pointerMoved();
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent event) {
        pointer = event.getPoint();
        double factor = Math.pow(2D, event.getPreciseWheelRotation() * WHEEL_ZOOM_EXPONENT);
        listener.zoomed(event.getX(), event.getY(), factor);
        listener.redrawNeeded();
        event.consume();
    }

    interface Listener {
        void pressed();

        void panned(double deltaX, double deltaZ);

        void zoomed(int screenX, int screenZ, double factor);

        void redrawNeeded();

        void pointerMoved();
    }
}
