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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.noise.NoiseStyle;
import org.teavm.jso.JSExport;

/** What the browser module offers to its loader script, noise.js. */
public final class NoiseModule {
    private NoiseModule() {
    }

    public static void main(String[] args) {
    }

    /** The names of the noise styles in the order of Iris. */
    @JSExport
    public static String[] styles() {
        NoiseStyle[] styles = NoiseStyle.values();
        String[] names = new String[styles.length];
        for (int index = 0; index < names.length; index++) {
            names[index] = styles[index].name();
        }
        return names;
    }

    @JSExport
    public static ScriptPack pack() {
        return new ScriptPack();
    }
}
