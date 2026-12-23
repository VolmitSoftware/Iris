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
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public class IrisSeaSurfaceDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisSeaSurfaceDecorator(Engine engine) {
        super(engine, "Sea Surface", IrisDecorationPart.SEA_SURFACE);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.SEA_SURFACE));
    }

    @BlockCoordinates
    @Override
    public void decorate(int x, int z, int realX, int realX1, int realX_1, int realZ, int realZ1, int realZ_1,
                         Hunk<NativeBlockState> data, IrisBiome biome, int height, int max) {
        int maxBaseY = Math.min(max, Math.min(getEngine().getHeight(), data.getHeight()) - 1);
        if (height < 0 || height >= maxBaseY) {
            return;
        }
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ, DecoratorCore.NO_CEILING);

        if (decorator == null) {
            return;
        }

        try {
            place(decorator, x, z, realX, realZ, data, biome, height, max, maxBaseY, runtime);
        } catch (Throwable e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void place(IrisDecorator decorator, int x, int z, int realX, int realZ, Hunk<NativeBlockState> data,
                       IrisBiome biome, int height, int max, int maxBaseY, PackRuntime runtime) {
        if (!decorator.isStacking()) {
            int targetY = height + 1;
            if (DecoratorCore.canReplaceStackTarget(data.get(x, targetY, z), false)) {
                NativeBlockState block = decorator.getBlockData100(biome, partRNG, realX, height, realZ, runtime);
                if (block != null) {
                    data.set(x, targetY, z, block);
                }
            }
            return;
        }

        int stack = Math.min(maxBaseY - height,
                DecoratorCore.computeStack(decorator, partRNG, realX, realZ, runtime, max - height));
        for (int i = 0; i < stack; i++) {
            int h = height + i;
            int targetY = h + 1;
            if (!DecoratorCore.canReplaceStackTarget(data.get(x, targetY, z), false)) {
                break;
            }
            double threshold = stack == 1 ? 1.0 : ((double) i) / (stack - 1);
            NativeBlockState block = threshold >= decorator.getTopThreshold()
                    ? decorator.getBlockDataForTop(biome, partRNG, realX, h, realZ, runtime)
                    : decorator.getBlockData100(biome, partRNG, realX, h, realZ, runtime);
            if (block == null) {
                break;
            }
            data.set(x, targetY, z, block);
        }
    }
}
