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

import art.arcane.iris.generation.mantle.CaveSample;
import org.teavm.jso.JSExport;

/** One opened cave for noise.js. */
public final class ScriptCave {
    private final CaveSample cave;
    private final String[] problem;

    ScriptCave(CaveSample cave, String[] problem) {
        this.cave = cave;
        this.problem = problem;
    }

    /** File, JSON path and message, or null when it opened. */
    @JSExport
    public String[] problem() {
        return problem;
    }

    @JSExport
    public String seed() {
        return Long.toString(cave.seed());
    }

    @JSExport
    public String[] biomes() {
        return cave.biomes().toArray(new String[0]);
    }

    @JSExport
    public boolean hasDensity() {
        return cave.hasDensity();
    }

    @JSExport
    public ScriptCaveView view(int x, int y, int z, int width, int height, int depth, int step) {
        return new ScriptCaveView(cave.view(new CaveSample.Box(x, y, z, width, height, depth, step)));
    }
}
