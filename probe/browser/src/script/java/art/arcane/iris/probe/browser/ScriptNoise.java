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
import org.teavm.jso.typedarrays.Float64Array;

/** One opened style, expression or generator for noise.js. */
public final class ScriptNoise {
    private final PreviewNoise noise;
    private final String[] problem;

    ScriptNoise(PreviewNoise noise, String[] problem) {
        this.noise = noise;
        this.problem = problem;
    }

    /** File, JSON path and message, or null when it opened. */
    @JSExport
    public String[] problem() {
        return problem;
    }

    @JSExport
    public boolean isVolume() {
        return noise.isVolume();
    }

    @JSExport
    public String[] fill(JSObject target, double x, double z, double step, int column, int row, int width, int from, int to) {
        return PackProblem.in(() -> noise.fill(new Grid(x, z, step, column, row, width), from, to, into(target, from)));
    }

    @JSExport
    public String[] fillAt(double y, JSObject target, double x, double z, double step, int column, int row, int width, int from, int to) {
        return PackProblem.in(() -> noise.fillAt(y, new Grid(x, z, step, column, row, width), from, to, into(target, from)));
    }

    @JSExport
    public String[] read(JSObject target, Float64Array places) {
        return PackProblem.in(() -> ScriptArrays.write(target, noise.read(places.copyToJavaArray()), 0));
    }

    private static PreviewNoise.Row into(JSObject target, int from) {
        return (row, values) -> ScriptArrays.write(target, values, (row - from) * values.length);
    }
}
