/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package org.teavm.classlib.java.awt;

/** TeaVM's own class cannot make a color of hue, saturation and brightness. */
public class TColor {
    private final int value;

    public TColor(int red, int green, int blue) {
        this(red << 16 | green << 8 | blue);
    }

    public TColor(int rgb) {
        value = 0xFF000000 | rgb;
    }

    public static TColor getHSBColor(float hue, float saturation, float brightness) {
        float sixth = (hue - (float) Math.floor(hue)) * 6F;
        int side = (int) sixth;
        float part = sixth - side;
        int most = channel(brightness);
        int least = channel(brightness * (1F - saturation));
        int falling = channel(brightness * (1F - saturation * part));
        int rising = channel(brightness * (1F - saturation * (1F - part)));
        if (saturation == 0F) {
            return new TColor(most, most, most);
        }
        return switch (side) {
            case 0 -> new TColor(most, rising, least);
            case 1 -> new TColor(falling, most, least);
            case 2 -> new TColor(least, most, rising);
            case 3 -> new TColor(least, falling, most);
            case 4 -> new TColor(rising, least, most);
            default -> new TColor(most, least, falling);
        };
    }

    private static int channel(float part) {
        return (int) (part * 255F + 0.5F);
    }

    public int getRGB() {
        return value;
    }

    public int getRed() {
        return value >> 16 & 0xFF;
    }

    public int getGreen() {
        return value >> 8 & 0xFF;
    }

    public int getBlue() {
        return value & 0xFF;
    }
}
