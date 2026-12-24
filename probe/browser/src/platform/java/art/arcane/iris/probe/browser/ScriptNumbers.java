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

import org.teavm.jso.JSBody;

/** What the script build adds to the arithmetic of TeaVM. */
public final class ScriptNumbers {
    private ScriptNumbers() {
    }

    @JSBody(params = "value", script = "return Math.fround(value);")
    private static native float nearest(float value);

    @JSBody(params = "value", script = "return +value;")
    private static native double operand(double value);

    public static float round(float value) {
        return nearest(value);
    }

    public static double group(double value) {
        return operand(value);
    }
}
