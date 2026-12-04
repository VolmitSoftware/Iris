/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.math.RNG;

/*
 * Floating island decoration path. Bypasses all canGoOn, slope, whitelist, and blacklist
 * gating from IrisSurfaceDecorator — the island top IS the biome's designated surface by
 * construction, so those material-compatibility checks are never meaningful here.
 */
public class FloatingDecorator {
    private static final IrisDecorationPart ISLAND_SURFACE = IrisDecorationPart.NONE;

    public static int decorateColumn(Engine engine, IrisBiome target, DecorationColumn column, int height, int max,
                                     RNG rng) {
        RNG gRNG = new RNG(DecoratorCore.partSeed(engine.getSeedManager().getComponent(), ISLAND_SURFACE));
        PackRuntime runtime = PackRuntime.of(engine);
        IrisDecorator decorator = DecoratorCore.pickDecorator(target, ISLAND_SURFACE, gRNG, rng, runtime,
                column.worldX(), column.worldZ());

        if (decorator == null) {
            return 0;
        }

        if (!decorator.isStacking()) {
            DecoratorCore.placeFloatingSimple(decorator, column, height, max, gRNG, runtime, engine.getMantle());
            return max > 1 ? 1 : 0;
        }

        return DecoratorCore.placeFloatingStacked(decorator, column, height, max, gRNG, runtime, engine.getMantle());
    }
}
