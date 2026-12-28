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

import org.teavm.jso.JSExport;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Int32Array;

/** The ores of one list for noise.js. */
public final class ScriptOres {
    private final PreviewOres ores;
    private final String[] problem;

    ScriptOres(PreviewOres ores, String[] problem) {
        this.ores = ores;
        this.problem = problem;
    }

    /** File, JSON path and message, or null when it opened. */
    @JSExport
    public String[] problem() {
        return problem;
    }

    @JSExport
    public String[] read(Int32Array places, JSObject answer) {
        return PackProblem.in(() -> ScriptArrays.give(answer, Int32Array.copyFromJavaArray(ores.read(places.copyToJavaArray()))));
    }
}
