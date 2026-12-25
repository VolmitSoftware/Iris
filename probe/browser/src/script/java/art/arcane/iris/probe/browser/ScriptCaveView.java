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
import org.teavm.jso.JSObject;

/** A box of blocks for noise.js. */
public final class ScriptCaveView {
    private final CaveSample.View view;

    ScriptCaveView(CaveSample.View view) {
        this.view = view;
    }

    @JSExport
    public int pieces() {
        return view.pieces();
    }

    @JSExport
    public String[] carve(int piece) {
        return PackProblem.in(() -> view.carve(piece));
    }

    @JSExport
    public String[] cells(JSObject target) {
        return PackProblem.in(() -> ScriptArrays.write(target, view.cells()));
    }

    @JSExport
    public String[] density(JSObject target, int layer) {
        return PackProblem.in(() -> ScriptArrays.write(target, view.density(layer), 0));
    }
}
