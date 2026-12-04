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
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public final class IrisSeaSurfaceDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisSeaSurfaceDecorator(Engine engine) {
        super(engine, "Sea Surface", IrisDecorationPart.SEA_SURFACE);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.SEA_SURFACE));
    }

    @BlockCoordinates
    @Override
    public void decorate(DecorationColumn column, IrisBiome biome, int height, int max) {
        int maxBaseY = Math.min(max, Math.min(getEngine().getHeight(), column.height()) - 1);
        if (height < 0 || height >= maxBaseY) {
            return;
        }
        int realX = column.worldX();
        int realZ = column.worldZ();
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ);

        if (decorator == null) {
            return;
        }

        try {
            place(decorator, column, biome, height, max, maxBaseY, runtime);
        } catch (Exception e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void place(IrisDecorator decorator, DecorationColumn column, IrisBiome biome, int height, int max,
                       int maxBaseY, PackRuntime runtime) {
        int realX = column.worldX();
        int realZ = column.worldZ();
        if (!decorator.isStacking()) {
            int targetY = height + 1;
            if (DecoratorCore.canReplaceStackTarget(column.get(targetY), false)) {
                NativeBlockState block = decorator.getBlockData100(biome, partRNG, realX, height, realZ, runtime);
                if (block != null) {
                    column.set(targetY, block);
                }
            }
            return;
        }

        int stack = Math.min(maxBaseY - height,
                DecoratorCore.computeStack(decorator, partRNG, realX, realZ, runtime, max - height));
        for (int i = 0; i < stack; i++) {
            int y = height + i;
            int targetY = y + 1;
            if (!DecoratorCore.canReplaceStackTarget(column.get(targetY), false)) {
                break;
            }
            double threshold = stack == 1 ? 1.0 : ((double) i) / (stack - 1);
            NativeBlockState block = threshold >= decorator.getTopThreshold()
                    ? decorator.getBlockDataForTop(biome, partRNG, realX, y, realZ, runtime)
                    : decorator.getBlockData100(biome, partRNG, realX, y, realZ, runtime);
            if (block == null) {
                break;
            }
            column.set(targetY, block);
        }
    }
}
