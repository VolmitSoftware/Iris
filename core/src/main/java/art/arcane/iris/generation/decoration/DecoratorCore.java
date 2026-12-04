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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;

final class DecoratorCore {

    private static final long SEED_OFFSET = 29356788L;
    private static final long PART_FACTOR = 10439677L;
    private static final String VINE = "minecraft:vine";
    private static final String WEEPING_VINES = "minecraft:weeping_vines";
    private static final String WEEPING_VINES_PLANT = "minecraft:weeping_vines_plant";
    private static final String TWISTING_VINES = "minecraft:twisting_vines";
    private static final String TWISTING_VINES_PLANT = "minecraft:twisting_vines_plant";
    private static volatile NativeBlockState weepingVines;
    private static volatile NativeBlockState weepingVinesPlant;
    private static volatile NativeBlockState twistingVines;
    private static volatile NativeBlockState twistingVinesPlant;

    /** Per-thread placement options; callers clear the mantle reference once a placement returns. */
    static final ThreadLocal<PlaceOpts> SCRATCH_OPTS = ThreadLocal.withInitial(PlaceOpts::new);


    static void skip(Throwable failure, IrisDecorator decorator, IrisData data, int x, int y, int z, IrisBiome biome) {
        GenerationFailures.rethrowEngineFailure(failure);
        GenerationFailures.skipPlacement(failure, "decoration", paletteLabel(decorator, data),
                x, y, z, biome == null ? "none" : biome.getLoadKey());
    }

    private static String paletteLabel(IrisDecorator decorator, IrisData data) {
        try {
            NativeBlockState[] palette = decorator.getBlockDataArray(data);
            if (palette.length == 0) {
                return "empty palette";
            }
            String first = palette[0] == null ? "null" : palette[0].key();
            return palette.length == 1 ? first : first + " +" + (palette.length - 1);
        } catch (Exception unreadable) {
            GenerationFailures.rethrowEngineFailure(unreadable);
            return "unreadable palette";
        }
    }

    static final class PlaceOpts {
        boolean caveSkipFluid;
        boolean underwater;
        int fluidHeight;
        int lowestY;
        EngineMantle mantle;

        void reset() {
            caveSkipFluid = false;
            underwater = false;
            fluidHeight = 0;
            lowestY = 0;
            mantle = null;
        }
    }

    static long partSeed(long baseSeed, int partOrdinal) {
        return baseSeed + SEED_OFFSET - (partOrdinal * PART_FACTOR);
    }

    static long partSeed(long baseSeed, IrisDecorationPart part) {
        return partSeed(baseSeed, part.ordinal());
    }

    static IrisDecorator pickDecorator(IrisBiome biome, IrisDecorationPart part, RNG chanceRng,
                                       RNG columnRng, PackRuntime runtime, double realX, double realZ) {
        IrisDecorator[] bucket = biome.getDecoratorBucket(part);
        if (bucket.length == 0) {
            return null;
        }

        DecoratorRuntime[] decoratorRuntimes = runtime.biome(biome).decorators(part);
        IrisDecorator picked = null;
        int count = 0;

        for (int index = 0; index < bucket.length; index++) {
            IrisDecorator candidate = bucket[index];
            try {
                if (candidate.passesChanceGate(chanceRng, realX, realZ, decoratorRuntimes[index])) {
                    count++;
                    if (count == 1 || columnRng.nextInt(count) == 0) {
                        picked = candidate;
                    }
                }
            } catch (Exception e) {
                skip(e, candidate, runtime.data(), (int) realX, -1, (int) realZ, biome);
            }
        }

        return picked;
    }

    static void placeSurfaceSingle(IrisDecorator decorator, DecorationColumn column, int height, RNG rng,
                                   PackRuntime runtime, PlaceOpts opts) {
        if (!column.containsY(height)) {
            return;
        }

        NativeBlockState surface = column.get(height);
        NativeBlockState block = decorator.pickBlockData(rng, runtime, column.worldX(), column.worldZ());
        if (lacksSupport(decorator, block, surface, opts.underwater)) {
            return;
        }
        if (decorator.getForceBlock() != null) {
            if (opts.caveSkipFluid && BlockStates.isFluid(surface)) {
                return;
            }
            column.set(height, fixFacesForHunk(
                    decorator.getForceBlock().getBlockData(runtime.data()), column, height, opts.mantle));
        }
        if (!decorator.isForcePlace() && !allowsSurface(decorator, surface, runtime.data())) {
            return;
        }
        if (!IrisSugarCane.canPlace(block, column, height + 1, engineOf(opts.mantle))) {
            return;
        }
        if (IrisSpeleothems.isSpike(block)) {
            placeSingleSpike(block, column, height + 1, true, opts.underwater && !opts.caveSkipFluid);
            return;
        }
        if (isTwoBlockPlant(block)) {
            placeSurfaceTwoBlockPlant(decorator, block, column, height + 1, runtime, opts);
            return;
        }

        int targetY = height + 1;
        if (targetY < column.height() && BlockStates.isAir(column.get(targetY))) {
            column.set(targetY, fixFacesForHunk(block, column, targetY, opts.mantle));
        }
    }

    private static boolean lacksSupport(IrisDecorator decorator, NativeBlockState block, NativeBlockState surface,
                                        boolean underwater) {
        return !IrisSpeleothems.isSpike(block) && !underwater && !canGoOn(block, surface)
                && !decorator.isForcePlace() && decorator.getForceBlock() == null;
    }

    private static void placeSurfaceTwoBlockPlant(IrisDecorator decorator, NativeBlockState plant,
                                                  DecorationColumn column, int lowerY, PackRuntime runtime,
                                                  PlaceOpts opts) {
        int upperY = lowerY + 1;
        if (!canPlaceTwoBlockPlant(column, lowerY, upperY, opts.caveSkipFluid)) {
            return;
        }

        try {
            NativeBlockState upper = plant.withProperty("half", "upper");
            NativeBlockState lower = fixFacesForHunk(plant.withProperty("half", "lower"), column, lowerY, opts.mantle);
            column.set(lowerY, lower);
            column.set(upperY, IrisProceduralBlocks.normalizeWaterlogging(upper, column.get(upperY), true));
        } catch (Exception e) {
            skip(e, decorator, runtime.data(), column.worldX(), lowerY, column.worldZ(), null);
        }
    }

    private static boolean matchesPalette(NativeBlockState[] palette, NativeBlockState surface) {
        if (surface == null) {
            return false;
        }
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == surface || surface.matches(palette[i])) {
                return true;
            }
        }

        return false;
    }

    static void placeSingleAt(IrisDecorator decorator, DecorationColumn column, int height, RNG rng,
                              PackRuntime runtime, boolean applyFixFaces, EngineMantle mantle) {
        NativeBlockState block = decorator.pickBlockData(rng, runtime, column.worldX(), column.worldZ());
        if (block == null) {
            return;
        }
        if (!IrisSugarCane.canPlace(block, column, height, engineOf(mantle))) {
            return;
        }
        if (IrisSpeleothems.isSpike(block)) {
            if (height + 1 < column.height() && allowsSurface(decorator, column.get(height + 1), runtime.data())) {
                placeSingleSpike(block, column, height, false, false);
            }
            return;
        }
        if (applyFixFaces) {
            block = fixFacesForHunk(block, column, height, mantle);
        }
        column.set(height, IrisProceduralBlocks.normalizeWaterlogging(block, column.get(height), true));
    }

    static void placeStackUp(IrisDecorator decorator, DecorationColumn column, int height, int max, RNG rng,
                             PackRuntime runtime, PlaceOpts opts) {
        if (!column.containsY(height)) {
            return;
        }

        NativeBlockState support = column.get(height);
        if (!allowsSurface(decorator, support, runtime.data())) {
            return;
        }
        int stack = computeStack(decorator, rng, column.worldX(), column.worldZ(), runtime,
                stackUpRoom(height, max, opts));
        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int y = height + 1 + i;
            if (y >= column.height()) {
                break;
            }
            NativeBlockState existing = column.get(y);
            if (isBlockedStackTarget(existing, opts)) {
                break;
            }
            boolean top = isStackTop(decorator, i, stack, 1.0);
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = pickStackBlock(decorator, top, rng, runtime, column);
                sampledTop = top;
            }
            NativeBlockState block = sampledBlock;
            if (block == null || !IrisSugarCane.canPlace(block, column, y, engineOf(opts.mantle))) {
                break;
            }
            if (!fitsStackUp(block, column, y, i == 0, support, opts)) {
                break;
            }
            if (IrisSpeleothems.isSpike(block)) {
                block = IrisSpeleothems.orient(block, existing, true);
                hasSpikes = true;
            }
            column.set(y, IrisProceduralBlocks.normalizeWaterlogging(stackedVineBlock(block, stack, i), existing, true));
            placed++;
        }
        finishCutVineTip(column, placed, stack, height + placed);
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(column.output(), column.localX(), column.localZ(), height + 1, placed, true);
        }
    }

    private static int stackUpRoom(int height, int max, PlaceOpts opts) {
        return opts.underwater ? Math.min(max, opts.fluidHeight - height) : max;
    }

    private static boolean fitsStackUp(NativeBlockState block, DecorationColumn column, int y, boolean firstBlock,
                                       NativeBlockState support, PlaceOpts opts) {
        if (IrisSpeleothems.isSpike(block)) {
            return IrisSpeleothems.canPlace(block, column.output(), column.localX(), column.localZ(), y, true,
                    opts.underwater);
        }
        return !firstBlock || opts.underwater || canGoOn(block, support);
    }

    static void placeStackDown(IrisDecorator decorator, DecorationColumn column, int height, int max, RNG rng,
                               PackRuntime runtime, PlaceOpts opts) {
        if (!column.containsY(height)) {
            return;
        }
        NativeBlockState support = column.containsY(height + 1) ? column.get(height + 1) : null;
        if (!allowsSurface(decorator, support, runtime.data())) {
            return;
        }
        int stack = computeStack(decorator, rng, column.worldX(), column.worldZ(), runtime, max);
        int lowestY = Math.max(0, opts.lowestY);
        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int y = height - i;
            if (y < lowestY) {
                break;
            }
            NativeBlockState existing = column.get(y);
            if (isBlockedStackTarget(existing, opts)) {
                break;
            }
            boolean top = isStackTop(decorator, i, stack, 1.0);
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = pickStackBlock(decorator, top, rng, runtime, column);
                sampledTop = top;
            }
            NativeBlockState block = sampledBlock;
            if (block == null || !IrisSugarCane.canPlace(block, column, y, engineOf(opts.mantle))) {
                break;
            }
            if (IrisSpeleothems.isSpike(block)) {
                if (!IrisSpeleothems.canPlace(block, column.output(), column.localX(), column.localZ(), y, false,
                        opts.underwater)) {
                    break;
                }
                block = IrisSpeleothems.orient(block, existing, false);
                hasSpikes = true;
            }
            block = stackedVineBlock(block, stack, i);
            column.set(y, fixFacesForHunk(block, column, y, opts.mantle));
            placed++;
        }
        finishCutVineTip(column, placed, stack, height - placed + 1);
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(column.output(), column.localX(), column.localZ(), height, placed, false);
        }
    }

    static void placeFloatingSimple(IrisDecorator decorator, DecorationColumn column, int height, int max, RNG rng,
                                    PackRuntime runtime, EngineMantle mantle) {
        if (!hasFloatingSurface(column, height)) {
            return;
        }
        NativeBlockState block = decorator.pickBlockData(rng, runtime, column.worldX(), column.worldZ());
        if (block == null || !IrisSugarCane.canPlace(block, column, height + 1, engineOf(mantle))) {
            return;
        }
        if (IrisSpeleothems.isSpike(block)) {
            if (max > 1 && allowsSurface(decorator, column.get(height), runtime.data())) {
                placeSingleSpike(block, column, height + 1, true, false);
            }
            return;
        }
        if (isTwoBlockPlant(block)) {
            if (max > 2) {
                placeFloatingTwoBlockPlant(decorator, block, column, height + 1, runtime);
            }
            return;
        }

        if (max > 1 && height + 1 < column.height()) {
            column.set(height + 1, IrisProceduralBlocks.normalizeWaterlogging(block, column.get(height + 1), true));
        }
    }

    private static void placeFloatingTwoBlockPlant(IrisDecorator decorator, NativeBlockState plant,
                                                   DecorationColumn column, int lowerY, PackRuntime runtime) {
        int upperY = lowerY + 1;
        if (!canPlaceTwoBlockPlant(column, lowerY, upperY, false)) {
            return;
        }

        try {
            NativeBlockState upper = plant.withProperty("half", "upper");
            NativeBlockState lower = plant.withProperty("half", "lower");
            column.set(lowerY, IrisProceduralBlocks.normalizeWaterlogging(lower, column.get(lowerY), true));
            column.set(upperY, IrisProceduralBlocks.normalizeWaterlogging(upper, column.get(upperY), true));
        } catch (Exception e) {
            skip(e, decorator, runtime.data(), column.worldX(), lowerY, column.worldZ(), null);
        }
    }

    static int placeFloatingStacked(IrisDecorator decorator, DecorationColumn column, int height, int max, RNG rng,
                                    PackRuntime runtime, EngineMantle mantle) {
        if (!hasFloatingSurface(column, height)) {
            return 0;
        }
        int stack = computeStack(decorator, rng, column.worldX(), column.worldZ(), runtime, max);
        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int y = height + 1 + i;
            if (y >= height + max || y >= column.height()) {
                break;
            }
            boolean top = isStackTop(decorator, i, stack, 0.0);
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = pickStackBlock(decorator, top, rng, runtime, column);
                sampledTop = top;
            }
            NativeBlockState block = sampledBlock;
            if (block == null || !IrisSugarCane.canPlace(block, column, y, engineOf(mantle))) {
                break;
            }
            if (IrisSpeleothems.isSpike(block)) {
                if (!allowsSurface(decorator, column.get(height), runtime.data())
                        || !IrisSpeleothems.canPlace(block, column.output(), column.localX(), column.localZ(), y,
                        true, false)) {
                    break;
                }
                block = IrisSpeleothems.orient(block, column.get(y), true);
                hasSpikes = true;
            }
            block = stackedVineBlock(block, stack, i);
            column.set(y, IrisProceduralBlocks.normalizeWaterlogging(block, column.get(y), true));
            placed++;
        }
        finishCutVineTip(column, placed, stack, height + placed);
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(column.output(), column.localX(), column.localZ(), height + 1, placed, true);
        }
        return placed;
    }

    private static boolean isBlockedStackTarget(NativeBlockState existing, PlaceOpts opts) {
        return !canReplaceStackTarget(existing, opts.underwater) || opts.caveSkipFluid && BlockStates.isFluid(existing);
    }

    private static boolean isStackTop(IrisDecorator decorator, int index, int stack, double singleBlockThreshold) {
        double threshold = stack == 1 ? singleBlockThreshold : ((double) index) / (stack - 1);
        return threshold >= decorator.getTopThreshold();
    }

    private static NativeBlockState pickStackBlock(IrisDecorator decorator, boolean top, RNG rng, PackRuntime runtime,
                                                   DecorationColumn column) {
        return top
                ? decorator.pickBlockDataTop(rng, runtime, column.worldX(), column.worldZ())
                : decorator.pickBlockData(rng, runtime, column.worldX(), column.worldZ());
    }

    private static boolean isTwoBlockPlant(NativeBlockState block) {
        String half = block == null ? null : IrisProceduralBlocks.propertyValue(block, "half");
        return "upper".equals(half) || "lower".equals(half);
    }

    private static Engine engineOf(EngineMantle mantle) {
        return mantle == null ? null : mantle.getEngine();
    }

    private static boolean hasFloatingSurface(DecorationColumn column, int height) {
        return column.containsY(height) && BlockStates.isSolid(column.get(height));
    }

    static NativeBlockState fixFacesForHunk(NativeBlockState state, DecorationColumn column, int y, EngineMantle mantle) {
        state = IrisProceduralBlocks.normalizeWaterlogging(state, column.get(y), true);
        if (!BlockStates.isVineBlock(state)) {
            return state;
        }
        DecoratorPlatformHooks.FaceFixer fixer = DecoratorPlatformHooks.faceFixer();
        if (fixer != null) {
            return fixer.fixFaces(state, column, y, mantle);
        }
        BlockData cloned = ((BlockData) state.nativeHandle()).clone();
        MultipleFacing facing = (MultipleFacing) cloned;
        if (keepSupportedSides(facing, VINE.equals(IrisProceduralBlocks.materialKey(state)), column, y, mantle)) {
            return BukkitBlockState.of(cloned);
        }
        for (BlockFace face : facing.getFaces()) {
            facing.setFace(face, false);
        }

        boolean found = false;
        for (BlockFace face : Faces.CARTESIAN) {
            if (facing.getAllowedFaces().contains(face) && sturdy(face, column, y, mantle)) {
                found = true;
                facing.setFace(face, true);
            }
        }
        if (!found) {
            BlockFace fallback = facing.getAllowedFaces().contains(BlockFace.DOWN) ? BlockFace.DOWN : BlockFace.UP;
            if (facing.getAllowedFaces().contains(fallback)) {
                facing.setFace(fallback, true);
            }
        }
        return BukkitBlockState.of(cloned);
    }

    private static boolean keepSupportedSides(MultipleFacing facing, boolean vine, DecorationColumn column, int y,
                                              EngineMantle mantle) {
        boolean ceiling = sturdy(BlockFace.UP, column, y, mantle);
        boolean side = false;
        for (BlockFace face : Faces.SIDES) {
            if (!facing.getAllowedFaces().contains(face) || !facing.hasFace(face)) {
                continue;
            }
            if (sturdy(face, column, y, mantle) || vine && (ceiling || vineAboveCarries(face, column, y, mantle))) {
                side = true;
            } else {
                facing.setFace(face, false);
            }
        }
        if (!side) {
            return false;
        }
        if (facing.getAllowedFaces().contains(BlockFace.UP)) {
            facing.setFace(BlockFace.UP, ceiling);
        }
        if (facing.getAllowedFaces().contains(BlockFace.DOWN) && facing.hasFace(BlockFace.DOWN) && !sturdy(BlockFace.DOWN, column, y, mantle)) {
            facing.setFace(BlockFace.DOWN, false);
        }
        return true;
    }

    private static boolean sturdy(BlockFace face, DecorationColumn column, int y, EngineMantle mantle) {
        int neighbourY = y + face.getModY();
        BlockFace attached = face.getOppositeFace();
        if (mantle != null && sturdy(mantle.getMantle().get(column.worldX() + face.getModX(), neighbourY,
                column.worldZ() + face.getModZ(), NativeBlockState.class), attached)) {
            return true;
        }
        int neighbourX = column.localX() + face.getModX();
        int neighbourZ = column.localZ() + face.getModZ();
        return neighbourX >= 0 && neighbourX <= 15 && neighbourZ >= 0 && neighbourZ <= 15 && neighbourY >= 0 && neighbourY < column.height()
                && sturdy(column.output().get(neighbourX, neighbourY, neighbourZ), attached);
    }

    private static boolean sturdy(NativeBlockState state, BlockFace attached) {
        return state != null && ((BlockData) state.nativeHandle()).isFaceSturdy(attached, BlockSupport.FULL);
    }

    private static boolean vineAboveCarries(BlockFace face, DecorationColumn column, int y, EngineMantle mantle) {
        if (mantle != null && carries(mantle.getMantle().get(column.worldX(), y + 1, column.worldZ(),
                NativeBlockState.class), face)) {
            return true;
        }
        return y + 1 < column.height() && carries(column.get(y + 1), face);
    }

    private static boolean carries(NativeBlockState state, BlockFace face) {
        return state != null && state.nativeHandle() instanceof MultipleFacing facing
                && VINE.equals(IrisProceduralBlocks.materialKey(state)) && facing.hasFace(face);
    }

    static boolean canGoOn(NativeBlockState decorator, NativeBlockState surface) {
        if (!BlockStates.canPlaceOnto(decorator, surface)) {
            return false;
        }
        return IrisSugarCane.isSugarCane(decorator) || IrisSpeleothems.isSturdy(surface, true);
    }

    static boolean isValidShorelineSupport(IrisDecorator decorator, NativeBlockState decorant, NativeBlockState surface) {
        return surface != null
                && BlockStates.isSolid(surface)
                && (decorator.isForcePlace() || canGoOn(decorant, surface));
    }

    static boolean canReplaceStackTarget(NativeBlockState state, boolean allowFluid) {
        return BlockStates.isAir(state) || allowFluid && BlockStates.isFluid(state);
    }

    private static boolean canPlaceTwoBlockPlant(DecorationColumn column, int lowerY, int upperY, boolean caveSkipFluid) {
        if (lowerY < 0 || upperY >= column.height()) {
            return false;
        }

        NativeBlockState lower = column.get(lowerY);
        NativeBlockState upper = column.get(upperY);
        return BlockStates.isAir(lower) && BlockStates.isAir(upper)
                && (!caveSkipFluid || !BlockStates.isFluid(lower) && !BlockStates.isFluid(upper));
    }

    static int computeStack(IrisDecorator decorator, RNG rng, double realX, double realZ,
                                    PackRuntime runtime, int max) {
        int stack = decorator.getHeight(rng, realX, realZ, runtime);
        if (decorator.isScaleStack()) {
            stack = Math.min((int) Math.ceil((double) max * ((double) stack / 100)), decorator.getAbsoluteMaxStack());
        } else {
            stack = Math.min(max, stack);
        }
        return stack;
    }

    static boolean allowsSurface(IrisDecorator decorator, NativeBlockState surface, IrisData data) {
        return decorator.isForcePlace()
                || (decorator.getWhitelist() == null || matchesPalette(decorator.getWhitelistArray(data), surface))
                && (decorator.getBlacklist() == null || !matchesPalette(decorator.getBlacklistArray(data), surface));
    }

    private static void placeSingleSpike(NativeBlockState spike, DecorationColumn column, int y, boolean upward,
                                         boolean allowWater) {
        Hunk<NativeBlockState> data = column.output();
        if (!IrisSpeleothems.canPlace(spike, data, column.localX(), column.localZ(), y, upward, allowWater)) {
            return;
        }
        NativeBlockState existing = column.get(y);
        column.set(y, IrisProceduralBlocks.normalizeWaterlogging(IrisSpeleothems.orient(spike, existing, upward), existing, true));
        IrisSpeleothems.finishColumn(data, column.localX(), column.localZ(), y, 1, upward);
    }

    private static void finishCutVineTip(DecorationColumn column, int placed, int stack, int tipY) {
        if (placed == 0 || placed >= stack) {
            return;
        }
        NativeBlockState state = column.get(tipY);
        NativeBlockState tip = stackedVineBlock(state, 1, 0);
        if (tip != state) {
            column.set(tipY, tip);
        }
    }

    static String stackedVineKey(NativeBlockState state, int stack, int index) {
        String material = IrisProceduralBlocks.materialKey(state);
        boolean tip = index == stack - 1;
        return switch (material) {
            case WEEPING_VINES, WEEPING_VINES_PLANT -> tip ? WEEPING_VINES : WEEPING_VINES_PLANT;
            case TWISTING_VINES, TWISTING_VINES_PLANT -> tip ? TWISTING_VINES : TWISTING_VINES_PLANT;
            default -> null;
        };
    }

    private static NativeBlockState stackedVineBlock(NativeBlockState state, int stack, int index) {
        String key = stackedVineKey(state, stack, index);
        if (key == null) {
            return state;
        }
        return switch (key) {
            case WEEPING_VINES -> weepingVines == null ? weepingVines = BlockStates.getState(key) : weepingVines;
            case WEEPING_VINES_PLANT -> weepingVinesPlant == null ? weepingVinesPlant = BlockStates.getState(key) : weepingVinesPlant;
            case TWISTING_VINES -> twistingVines == null ? twistingVines = BlockStates.getState(key) : twistingVines;
            case TWISTING_VINES_PLANT -> twistingVinesPlant == null ? twistingVinesPlant = BlockStates.getState(key) : twistingVinesPlant;
            default -> state;
        };
    }

    private static final class Faces {
        private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
        private static final BlockFace[] CARTESIAN = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST,
                BlockFace.UP, BlockFace.DOWN};
    }
}
