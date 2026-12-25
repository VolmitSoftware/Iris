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
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Float64Array;
import org.teavm.jso.typedarrays.Int32Array;
import org.teavm.jso.typedarrays.Int8Array;
import org.teavm.jso.typedarrays.TypedArray;

/** The typed arrays of a caller. */
final class ScriptArrays {
    private ScriptArrays() {
    }

    static void write(JSObject target, double[] values, int start) {
        set(target, Float64Array.copyFromJavaArray(values), start);
    }

    /** For an array whose length the caller does not know. */
    @JSBody(params = {"answer", "values"}, script = "answer.values = values;")
    static native void give(JSObject answer, Int32Array values);

    static void write(JSObject target, byte[] values) {
        set(target, Int8Array.copyFromJavaArray(values), 0);
    }

    @JSBody(params = {"target", "values", "start"}, script = "target.set(values, start);")
    private static native void set(JSObject target, TypedArray values, int start);
}
