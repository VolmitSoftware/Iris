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

package art.arcane.iris.localization;

import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Legacy chat colors and their MiniMessage markup.
 */
public enum LegacyChatColor {
    BLACK('0', "#000000"),
    DARK_BLUE('1', "#0000AA"),
    DARK_GREEN('2', "#00AA00"),
    DARK_AQUA('3', "#00AAAA"),
    DARK_RED('4', "#AA0000"),
    DARK_PURPLE('5', "#AA00AA"),
    GOLD('6', "#FFAA00"),
    GRAY('7', "#AAAAAA"),
    DARK_GRAY('8', "#555555"),
    BLUE('9', "#5555FF"),
    GREEN('a', "#55FF55"),
    /** Iris green; it shares GREEN's legacy code and wins that code when markup is generated. */
    IRIS("<#1bb19e>", 'a', "#1bb19e", false),
    AQUA('b', "#55FFFF"),
    RED('c', "#FF5555"),
    LIGHT_PURPLE('d', "#FF55FF"),
    YELLOW('e', "#FFFF55"),
    WHITE('f', "#FFFFFF"),
    MAGIC("<obf>", 'k', "#000000", true),
    BOLD("^", 'l', "#000000", true),
    STRIKETHROUGH("^", 'm', "#000000", true),
    UNDERLINE("<underlined>", 'n', "#000000", true),
    ITALIC("^", 'o', "#000000", true),
    RESET('r', "#000000");

    /**
     * The special character which prefixes all chat colour codes. Use this if you
     * need to dynamically convert colour codes from your custom format.
     */
    public static final char COLOR_CHAR = '\u00A7';
    private static final Pattern STRIP_COLOR_PATTERN = Pattern.compile("(?i)" + COLOR_CHAR + "[0-9A-FK-ORX]");
    private static final Map<Character, LegacyChatColor> BY_CHAR = new HashMap<>();
    private static final String TOKEN_FROM_NAME = "^";

    static {
        for (LegacyChatColor color : values()) {
            BY_CHAR.put(color.code, color);
        }
    }

    private final char code;
    private final String token;
    private final String hex;
    private final boolean isFormat;
    private final String toString;

    LegacyChatColor(char code, String hex) {
        this(TOKEN_FROM_NAME, code, hex, false);
    }

    LegacyChatColor(String token, char code, String hex, boolean isFormat) {
        this.code = code;
        this.token = token.equals(TOKEN_FROM_NAME) ? "<" + name().toLowerCase(Locale.ROOT) + ">" : token;
        this.hex = hex;
        this.isFormat = isFormat;
        this.toString = new String(new char[]{COLOR_CHAR, code});
    }

    /** Spins a color around the HSB wheel: hue by degrees, saturation and brightness by 1/255 steps, clamped. */
    public static String spinToHex(LegacyChatColor color, int hueDegrees, int saturationSteps, int brightnessSteps) {
        java.awt.Color rgb = java.awt.Color.decode(color.hex());
        float[] hsb = java.awt.Color.RGBtoHSB(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), null);
        java.awt.Color spun = java.awt.Color.getHSBColor(
                spinHue(hsb[0], hueDegrees),
                shiftChannel(hsb[1], saturationSteps),
                shiftChannel(hsb[2], brightnessSteps));
        return "#" + Integer.toHexString(spun.getRGB()).substring(2);
    }

    private static float spinHue(float hue, int degrees) {
        return Math.floorMod((int) Math.floor(hue * 360) + degrees, 360) / 360F;
    }

    private static float shiftChannel(float value, int steps) {
        return Math.clamp(((int) Math.floor(value * 255) + steps) / 255F, 0F, 1F);
    }

    public static String escapeTags(String s) {
        return MiniMessage.miniMessage().escapeTags(s);
    }

    public static LegacyChatColor getByChar(char code) {
        return BY_CHAR.getOrDefault(code, WHITE);
    }

    public static String stripColor(final String input) {
        if (input == null) {
            return null;
        }

        return STRIP_COLOR_PATTERN.matcher(input).replaceAll("");
    }

    public static String strip(final String input) {
        if (input == null) {
            return null;
        }

        return MiniMessage.miniMessage().stripTags(stripColor(input));
    }

    public static String translateAlternateColorCodes(char altColorChar, String textToTranslate) {
        if (textToTranslate == null) {
            return null;
        }

        char[] b = textToTranslate.toCharArray();
        for (int i = 0; i < b.length - 1; i++) {
            if (b[i] == altColorChar && "0123456789AaBbCcDdEeFfKkLlMmNnOoRr".indexOf(b[i + 1]) > -1) {
                b[i] = LegacyChatColor.COLOR_CHAR;
                b[i + 1] = Character.toLowerCase(b[i + 1]);
            }
        }
        return new String(b);
    }

    @Override
    public String toString() {
        return toString;
    }

    public String token() {
        return token;
    }

    public boolean isFormat() {
        return isFormat;
    }

    /** The color's RGB hex, or black for formats and reset. */
    public String hex() {
        return hex;
    }
}
