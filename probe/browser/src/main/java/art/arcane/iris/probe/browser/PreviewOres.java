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

import art.arcane.iris.generation.decoration.IrisOreGenerator;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

/** Where the ores of one list lie. Several threads may ask. */
public final class PreviewOres {
    /** The numbers of a place: x, z and the height above the bottom of the dimension. */
    public static final int PLACE = 3;
    /** The answer where none lies. */
    public static final int NONE = -1;

    private final IrisOreGenerator[] ores;
    private final IrisOreGenerator.OreChance[] chances;

    PreviewOres(List<IrisOreGenerator> ores, PreviewRuntime runtime, long seed) {
        this.ores = ores.toArray(new IrisOreGenerator[0]);
        chances = new IrisOreGenerator.OreChance[this.ores.length];
        long rolled = new RNG(new SeedManager(seed).getTerrain()).getSeed();
        for (int index = 0; index < chances.length; index++) {
            chances[index] = this.ores[index].createChance(rolled, runtime);
        }
    }

    /** The place in the list of the ore at each of the places. Where several reach a block, the first one lies there. */
    public int[] read(int[] places) {
        int[] found = new int[places.length / PLACE];
        for (int index = 0; index < found.length; index++) {
            found[index] = at(places[index * PLACE], places[index * PLACE + 2], places[index * PLACE + 1]);
        }
        return found;
    }

    private int at(int x, int y, int z) {
        for (int index = 0; index < ores.length; index++) {
            if (ores[index].reaches(x, y, z, chances[index])) {
                return index;
            }
        }
        return NONE;
    }
}
