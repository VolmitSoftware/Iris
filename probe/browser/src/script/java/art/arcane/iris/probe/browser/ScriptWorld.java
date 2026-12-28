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

/** A world for noise.js. */
public final class ScriptWorld {
    private final PreviewWorld world;
    private final String[] problem;

    ScriptWorld(PreviewWorld world, String[] problem) {
        this.world = world;
        this.problem = problem;
    }

    /** File, JSON path and message, or null when it opened. */
    @JSExport
    public String[] problem() {
        return problem;
    }

    @JSExport
    public int revision() {
        return world.revision();
    }

    @JSExport
    public String[] regions() {
        return world.regions().toArray(new String[0]);
    }

    @JSExport
    public String[] biomes() {
        return world.biomes().toArray(new String[0]);
    }

    @JSExport
    public String[] colors() {
        return world.colors().toArray(new String[0]);
    }

    @JSExport
    public String[] missing() {
        return world.missing().toArray(new String[0]);
    }

    @JSExport
    public int bendStep() {
        return world.bendStep();
    }

    @JSExport
    public int bottom() {
        return world.bottom();
    }

    @JSExport
    public int top() {
        return world.top();
    }

    @JSExport
    public int fluid() {
        return world.fluid();
    }

    @JSExport
    public String[] ground(int x, int z) {
        return world.ground(x, z).toArray(new String[0]);
    }

    @JSExport
    public String[] solids(int x, int z, int width, int depth, JSObject answer) {
        return PackProblem.in(() -> ScriptArrays.give(answer, Int32Array.copyFromJavaArray(world.solids(x, z, width, depth))));
    }

    /** @param arrays one typed array for every bit of the targets, in the order of the bits */
    @JSExport
    public String[] fill(int targets, JSObject[] arrays, double x, double z, double step, int column, int row, int width, int from, int to) {
        return PackProblem.in(() -> world.fill(Target.of(targets), new Grid(x, z, step, column, row, width), from, to,
                (target, current, values) -> ScriptArrays.write(arrays[Integer.bitCount(targets & (1 << target.ordinal()) - 1)],
                        values, (current - from) * width)));
    }
}
