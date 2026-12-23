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

package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.config.IrisCavePools;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;

/** The classes that shape cave pools and crevasses, for their constants. */
public final class CaveWaterParts {
    public static final Class<?> CUTTER = CavePoolCutter.class;
    public static final Class<?> DRESSER = CavePoolDresser.class;
    public static final Class<?> CREVASSES = CaveCrevasses.class;
    public static final Class<?> UNSET = CavePoolUnset.class;

    private CaveWaterParts() {
    }

    /** What a pool takes for a value that no place sets. */
    private static final class CavePoolUnset {
        private static final CavePolicy.Pools POOLS = unset(new IrisCavePools());
        private static final int cut = POOLS.cut();
        private static final int steps = POOLS.steps();
        private static final int rimWidth = POOLS.rimWidth();
        private static final double crustCover = POOLS.crustCover();

        private static CavePolicy.Pools unset(IrisCavePools config) {
            HydrologySettings.IntRange freeboard = new HydrologySettings.IntRange(config.getFreeboard().get(0), config.getFreeboard().get(1));
            return CavePolicy.Pools.of(new HydrologySettings.CavePools(config.isEnabled(), (float) config.getDensity(), config.getMinArea(),
                    config.getMaxArea(), config.getMaxDepth(), config.getRadius(), freeboard, config.getFluid(),
                    config.getDeepFluid(), config.getDeepFluidMaxY(), config.getStreamChance(), config.getInletChance()));
        }
    }
}
