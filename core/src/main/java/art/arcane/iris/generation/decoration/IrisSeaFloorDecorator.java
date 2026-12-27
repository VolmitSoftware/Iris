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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public class IrisSeaFloorDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisSeaFloorDecorator(Engine engine) {
        super(engine, "Sea Floor", IrisDecorationPart.SEA_FLOOR);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.SEA_FLOOR));
    }

    @BlockCoordinates
    @Override
    public void decorate(int x, int z, int realX, int realX1, int realX_1, int realZ, int realZ1, int realZ_1,
                         Hunk<NativeBlockState> data, IrisBiome biome, int height, int max) {
        int limit = Math.min(max, Math.min(getEngine().getHeight(), data.getHeight()));
        if (height < 0 || height >= limit) {
            return;
        }
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ, DecoratorCore.NO_CEILING);

        if (decorator == null) {
            return;
        }

        try {
            place(decorator, x, z, realX, realZ, data, biome, height, max, limit, runtime);
        } catch (Throwable e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void place(IrisDecorator decorator, int x, int z, int realX, int realZ, Hunk<NativeBlockState> data,
                       IrisBiome biome, int height, int max, int limit, PackRuntime runtime) {
        if (!decorator.isStacking()) {
            if (!decorator.isForcePlace() && !decorator.getSlopeCondition().isDefault()
                    && !decorator.getSlopeCondition().isValid(getComplex().getSlopeStream().get(realX, realZ))) {
                return;
            }
            NativeBlockState block = decorator.getBlockData100(biome, partRNG, realX, height, realZ, runtime);
            if (block != null && !B.isAir(block)) {
                data.set(x, height, z, block);
            }
            return;
        }

        int stack = Math.min(limit - height,
                DecoratorCore.computeStack(decorator, partRNG, realX, realZ, runtime, max - height));
        for (int i = 0; i < stack; i++) {
            int h = height + i;
            double threshold = stack == 1 ? 1.0 : ((double) i) / (stack - 1);
            NativeBlockState block = threshold >= decorator.getTopThreshold()
                    ? decorator.getBlockDataForTop(biome, partRNG, realX, h, realZ, runtime)
                    : decorator.getBlockData100(biome, partRNG, realX, h, realZ, runtime);
            if (block == null) {
                break;
            }
            // Packs list air for "nothing here", which is water below the surface.
            if (!B.isAir(block)) {
                data.set(x, h, z, block);
            }
        }
    }
}
