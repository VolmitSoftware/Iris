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
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public class IrisCeilingDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisCeilingDecorator(Engine engine) {
        super(engine, "Ceiling", IrisDecorationPart.CEILING);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.CEILING));
    }

    @BlockCoordinates
    @Override
    public void decorate(int x, int z, int realX, int realX1, int realX_1, int realZ, int realZ1, int realZ_1,
                         Hunk<NativeBlockState> data, IrisBiome biome, int height, int max) {
        decorate(x, z, realX, realX1, realX_1, realZ, realZ1, realZ_1, data, biome, biome.getInferredType(), height, max, DecoratorCore.NO_CEILING);
    }

    @BlockCoordinates
    public void decorate(int x, int z, int realX, int realX1, int realX_1, int realZ, int realZ1, int realZ_1,
                         Hunk<NativeBlockState> data, IrisBiome biome, InferredType inferredType, int height, int max, int headroom) {
        boolean caveSkipFluid = IrisSurfaceDecorator.skipsFluid(inferredType);
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ, headroom);

        if (decorator == null) {
            return;
        }

        try {
            place(decorator, x, z, realX, realZ, data, height, max, caveSkipFluid, runtime);
        } catch (Throwable e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void place(IrisDecorator decorator, int x, int z, int realX, int realZ, Hunk<NativeBlockState> data,
                       int height, int max, boolean caveSkipFluid, PackRuntime runtime) {
        if (!decorator.isStacking()) {
            if (caveSkipFluid) {
                NativeBlockState state = data.get(x, height, z);
                if (B.isFluid(state)) {
                    return;
                }
            }
            DecoratorCore.placeSingleAt(decorator, x, z, realX, height, realZ, data, partRNG, runtime, true, getEngine().getMantle());
            return;
        }

        DecoratorCore.PlaceOpts opts = DecoratorCore.SCRATCH_OPTS.get();
        opts.reset();
        opts.caveSkipFluid = caveSkipFluid;
        DecoratorCore.placeStackDown(decorator, x, z, realX, realZ, height, 0, data, partRNG, runtime, max, opts, getEngine().getMantle());
    }
}
