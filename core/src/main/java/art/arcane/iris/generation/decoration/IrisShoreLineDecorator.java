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
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

public final class IrisShoreLineDecorator extends IrisEngineDecorator {
    private final RNG partRNG;

    public IrisShoreLineDecorator(Engine engine) {
        super(engine, "Shore Line", IrisDecorationPart.SHORE_LINE);
        this.partRNG = new RNG(DecoratorCore.partSeed(getSeed(), IrisDecorationPart.SHORE_LINE));
    }

    @BlockCoordinates
    @Override
    public void decorate(DecorationColumn column, IrisBiome biome, int height, int max) {
        int realX = column.worldX();
        int realZ = column.worldZ();
        double localFluidHeight = getEngine().getMantle().getFluidHeight(realX, realZ);
        if (height != Math.round(localFluidHeight)) {
            return;
        }

        if (isDry(realX + 1, realZ) && isDry(realX - 1, realZ) && isDry(realX, realZ + 1) && isDry(realX, realZ - 1)) {
            return;
        }

        place(column, biome, height, max);
    }

    private boolean isDry(int worldX, int worldZ) {
        ProceduralStream<Double> heightStream = getComplex().getHeightStream();
        return Math.round(heightStream.get(worldX, worldZ)) >= getEngine().getMantle().getFluidHeight(worldX, worldZ);
    }

    public void decorateAcceptedShore(DecorationColumn column, IrisBiome biome, int height, int max) {
        place(column, biome, height, max);
    }

    private void place(DecorationColumn column, IrisBiome biome, int height, int max) {
        int realX = column.worldX();
        int realZ = column.worldZ();
        RNG rng = getRNG(realX, realZ);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        IrisDecorator decorator = DecoratorCore.pickDecorator(biome, getPart(), partRNG, rng, runtime, realX, realZ);

        if (decorator == null) {
            return;
        }

        if (!decorator.isForcePlace() && !decorator.getSlopeCondition().isDefault()
                && !decorator.getSlopeCondition().isValid(getComplex().getSlopeStream().get(realX, realZ))) {
            return;
        }

        try {
            placePicked(decorator, column, biome, height, max, runtime);
        } catch (Exception e) {
            DecoratorCore.skip(e, decorator, getData(), realX, height, realZ, biome);
        }
    }

    private void placePicked(IrisDecorator decorator, DecorationColumn column, IrisBiome biome, int height, int max,
                             PackRuntime runtime) {
        NativeBlockState support = column.get(height);
        if (support == null || !support.isSolid()) {
            return;
        }

        IrisSurfaceDecorator.AquaticPlacementSnapshot aquaticSnapshot = IrisSurfaceDecorator.captureAquaticPlacement(
                decorator, getData(), column, height, max);
        if (!decorator.isStacking()) {
            if (placeSingle(decorator, column, biome, height, support, false, runtime)) {
                aquaticSnapshot.restoreIfUnsupported(column);
            }
            return;
        }

        int stack = DecoratorCore.computeStack(decorator, partRNG, column.worldX(), column.worldZ(), runtime,
                max - height);
        if (stack == 1) {
            if (placeSingle(decorator, column, biome, height, support, true, runtime)) {
                aquaticSnapshot.restoreIfUnsupported(column);
            }
            return;
        }

        placeStack(decorator, column, biome, height, stack, support, runtime);
        aquaticSnapshot.restoreIfUnsupported(column);
    }

    private boolean placeSingle(IrisDecorator decorator, DecorationColumn column, IrisBiome biome, int height,
                                NativeBlockState support, boolean top, PackRuntime runtime) {
        int targetY = height + 1;
        if (targetY >= column.height() || !DecoratorCore.canReplaceStackTarget(column.get(targetY), false)) {
            return false;
        }
        NativeBlockState block = top
                ? decorator.getBlockDataForTop(biome, partRNG, column.worldX(), height, column.worldZ(), runtime)
                : decorator.getBlockData100(biome, partRNG, column.worldX(), height, column.worldZ(), runtime);
        if (block == null || !DecoratorCore.isValidShorelineSupport(decorator, block, support)
                || !IrisSugarCane.canPlace(block, column, targetY, getEngine())) {
            return false;
        }
        column.set(targetY, block);
        return true;
    }

    private void placeStack(IrisDecorator decorator, DecorationColumn column, IrisBiome biome, int height, int stack,
                            NativeBlockState support, PackRuntime runtime) {
        for (int i = 0; i < stack; i++) {
            int supportY = height + i;
            int targetY = supportY + 1;
            if (targetY >= column.height()
                    || !DecoratorCore.canReplaceStackTarget(column.get(targetY), false)) {
                break;
            }
            double threshold = ((double) i) / (stack - 1);
            NativeBlockState block = threshold >= decorator.getTopThreshold()
                    ? decorator.getBlockDataForTop(biome, partRNG, column.worldX(), supportY, column.worldZ(), runtime)
                    : decorator.getBlockData100(biome, partRNG, column.worldX(), supportY, column.worldZ(), runtime);
            if (block == null) {
                break;
            }
            if (!IrisSugarCane.canPlace(block, column, targetY, getEngine())) {
                break;
            }
            if (i == 0 && !DecoratorCore.isValidShorelineSupport(decorator, block, support)) {
                break;
            }
            column.set(targetY, block);
        }
    }
}
