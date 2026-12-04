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
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public final class IrisCeilingDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisCeilingDecorator(Engine engine) {
        super(engine, "Ceiling", IrisDecorationPart.CEILING);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.CEILING));
    }

    @BlockCoordinates
    @Override
    public void decorate(DecorationColumn column, IrisBiome biome, int height, int max) {
        decorate(column, biome, biome.getInferredType(), height, max);
    }

    @BlockCoordinates
    public void decorate(DecorationColumn column, IrisBiome biome, InferredType inferredType, int height, int max) {
        boolean caveSkipFluid = IrisSurfaceDecorator.skipsFluid(inferredType);
        int realX = column.worldX();
        int realZ = column.worldZ();
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ);

        if (decorator == null) {
            return;
        }

        try {
            place(decorator, column, height, max, caveSkipFluid, runtime);
        } catch (Exception e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void place(IrisDecorator decorator, DecorationColumn column, int height, int max, boolean caveSkipFluid,
                       PackRuntime runtime) {
        if (!decorator.isStacking()) {
            if (caveSkipFluid) {
                NativeBlockState state = column.get(height);
                if (BlockStates.isFluid(state)) {
                    return;
                }
            }
            DecoratorCore.placeSingleAt(decorator, column, height, partRNG, runtime, true, getEngine().getMantle());
            return;
        }

        DecoratorCore.PlaceOpts opts = DecoratorCore.SCRATCH_OPTS.get();
        opts.reset();
        opts.caveSkipFluid = caveSkipFluid;
        opts.mantle = getEngine().getMantle();
        try {
            DecoratorCore.placeStackDown(decorator, column, height, max, partRNG, runtime, opts);
        } finally {
            opts.mantle = null;
        }
    }
}
