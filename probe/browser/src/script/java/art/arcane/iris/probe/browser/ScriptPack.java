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
import org.teavm.jso.typedarrays.Int32Array;

import java.util.function.Supplier;

/** A pack for noise.js. */
public final class ScriptPack {
    private final PreviewPack pack = new PreviewPack();

    @JSExport
    public void put(String path, String text) {
        pack.put(path, text);
    }

    @JSExport
    public void remove(String path) {
        pack.remove(path);
    }

    @JSExport
    public String[] check(String path) {
        return PackProblem.in(() -> pack.check(path));
    }

    @JSExport
    public ScriptNoise open(String kind, String text, boolean content, int seedHigh, int seedLow) {
        Opened<PreviewNoise> opened = new Opened<>(() -> pack.open(PreviewPack.Kind.valueOf(kind), text, content, seed(seedHigh, seedLow)));
        return new ScriptNoise(opened.value, opened.problem);
    }

    @JSExport
    public ScriptWorld world(String dimension, int seedHigh, int seedLow) {
        Opened<PreviewWorld> opened = new Opened<>(() -> pack.world(dimension, seed(seedHigh, seedLow)));
        return new ScriptWorld(opened.value, opened.problem);
    }

    @JSExport
    public String[] chests(String table, int from, int to, Int32Array sizes, JSObject answer) {
        return PackProblem.in(() -> ScriptArrays.give(answer, Int32Array.copyFromJavaArray(pack.chests(table, from, to, sizes.copyToJavaArray()))));
    }

    @JSExport
    public ScriptOres ores(String text, int seedHigh, int seedLow) {
        Opened<PreviewOres> opened = new Opened<>(() -> pack.ores(text, seed(seedHigh, seedLow)));
        return new ScriptOres(opened.value, opened.problem);
    }

    /** @param offset moves a shape to another seed */
    @JSExport
    public ScriptCave cave(String text, String key, String dimension, int seedHigh, int seedLow, int offsetHigh, int offsetLow, int ground) {
        Opened<CaveSample> opened = new Opened<>(() -> pack.cave(text, key, dimension, seed(seedHigh, seedLow), seed(offsetHigh, offsetLow), ground));
        return new ScriptCave(opened.value, opened.problem);
    }

    private static long seed(int high, int low) {
        return (long) high << 32 | low & 0xFFFFFFFFL;
    }

    private static final class Opened<T> {
        private final String[] problem;
        private T value;

        private Opened(Supplier<T> opening) {
            problem = PackProblem.in(() -> value = opening.get());
        }
    }
}
