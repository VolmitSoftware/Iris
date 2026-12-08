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

import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.math.M;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;

import java.util.function.Function;

/**
 * Legacy chat text rendered as MiniMessage markup, normalised through Bungee chat first.
 */
public final class LegacyMarkup {
    private LegacyMarkup() {
    }

    public static String mini(String s) {
        return toMarkup(s, LegacyChatColor::token);
    }

    public static String pulse(String colorA, String colorB, double speed) {
        return "<gradient:" + colorA + ":" + colorB + ":" + pulse(speed) + ">";
    }

    private static String pulse(double speed) {
        return Form.f(invertSpread((((tick() * 15D * speed) % 1000D) / 1000D)), 3).replaceAll("\\Q,\\E", ".").replaceAll("\\Q?\\E", "-");
    }

    private static long tick() {
        return M.ms() / 16;
    }

    private static double invertSpread(double v) {
        return ((1D - v) * 2D) - 1D;
    }

    public static String aura(String s, int hrad, int srad, int vrad) {
        return aura(s, hrad, srad, vrad, 0.3D);
    }

    public static String aura(String s, int hrad, int srad, int vrad, double pulse) {
        if (hrad == 0 && srad == 0 && vrad == 0) {
            return mini(s);
        }
        return toMarkup(s, color -> pulse > 0
                ? pulse(LegacyChatColor.spinToHex(color, hrad, srad, vrad), LegacyChatColor.spinToHex(color, -hrad, -srad, -vrad), pulse)
                : "<gradient:" + LegacyChatColor.spinToHex(color, hrad, srad, vrad) + ":" + LegacyChatColor.spinToHex(color, -hrad, -srad, -vrad) + ">");
    }

    /**
     * Bungee normalises the legacy text first, so resets arrive as plain white and every code is a color or a format.
     * A color after a format closes the format, since legacy colors always cleared formatting.
     */
    private static String toMarkup(String legacy, Function<LegacyChatColor, String> colorTag) {
        StringBuilder markup = new StringBuilder();
        boolean codeFollows = false;
        boolean formatOpen = false;
        for (char character : compress(legacy).toCharArray()) {
            if (!codeFollows) {
                if (character == LegacyChatColor.COLOR_CHAR) {
                    codeFollows = true;
                } else {
                    markup.append(character);
                }
                continue;
            }
            codeFollows = false;
            LegacyChatColor code = LegacyChatColor.getByChar(character);
            if (code.isFormat()) {
                markup.append(code.token());
                formatOpen = true;
                continue;
            }
            if (formatOpen) {
                markup.append(LegacyChatColor.RESET.token());
                formatOpen = false;
            }
            markup.append(colorTag.apply(code));
        }
        return markup.toString();
    }

    // Spigot has no replacement for this Paper-deprecated API.
    @SuppressWarnings("deprecation")
    private static String compress(String legacy) {
        return BaseComponent.toLegacyText(TextComponent.fromLegacy(legacy));
    }
}
