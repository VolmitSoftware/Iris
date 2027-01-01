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
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;

final class DecoratorCore {

    /** Headroom of a spot outside caves, where no headroom rule applies. */
    static final int NO_CEILING = 0;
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
        } catch (Throwable unreadable) {
            GenerationFailures.rethrowEngineFailure(unreadable);
            return "unreadable palette";
        }
    }

    static final class PlaceOpts {
        boolean caveSkipFluid;
        boolean underwater;
        int fluidHeight;
        EngineMantle mantle;

        void reset() {
            caveSkipFluid = false;
            underwater = false;
            fluidHeight = 0;
            mantle = null;
        }
    }

    static long partSeed(long baseSeed, int partOrdinal) {
        return baseSeed + SEED_OFFSET - (partOrdinal * PART_FACTOR);
    }

    static long partSeed(long baseSeed, IrisDecorationPart part) {
        return partSeed(baseSeed, part.ordinal());
    }

    static IrisDecorator pickDecorator(IrisBiome biome, IrisDecorationPart part, RNG gRNG,
                                       RNG colRng, PackRuntime runtime, double realX, double realZ, int headroom) {
        return pickDecorator(biome, part, gRNG, colRng, null, runtime, realX, realZ, headroom);
    }

    /** @param colRng from {@link IrisEngineDecorator#columnRNG}; a deferred one is made once a second decorator passes */
    static IrisDecorator pickDecorator(IrisBiome biome, IrisEngineDecorator owner, RNG gRNG,
                                       RNG colRng, PackRuntime runtime, int realX, int realZ, int headroom) {
        return pickDecorator(biome, owner.getPart(), gRNG, colRng, owner.defersRNG() ? owner : null, runtime, realX, realZ, headroom);
    }

    private static IrisDecorator pickDecorator(IrisBiome biome, IrisDecorationPart part, RNG gRNG, RNG colRng,
                                               IrisEngineDecorator deferred, PackRuntime runtime,
                                               double realX, double realZ, int headroom) {
        IrisDecorator[] bucket = biome.getDecoratorBucket(part);
        if (bucket.length == 0) {
            return null;
        }

        DecoratorRuntime[] decoratorRuntimes = runtime.biome(biome).decorators(part);
        IrisDecorator picked = null;
        RNG columnRng = colRng;
        int count = 0;

        for (int index = 0; index < bucket.length; index++) {
            IrisDecorator d = bucket[index];
            try {
                if (headroom != NO_CEILING && !d.getHeadroom().allows(headroom)
                        || !d.passesChanceGate(gRNG, realX, realZ, decoratorRuntimes[index])) {
                    continue;
                }
            } catch (Throwable e) {
                skip(e, d, runtime.data(), (int) realX, -1, (int) realZ, biome);
                continue;
            }

            count++;
            // A failure here is the column's and not the decorator's, so nothing skips it.
            if (count > 1 && columnRng == null && deferred != null) {
                columnRng = deferred.getRNG((int) realX, (int) realZ);
            }
            try {
                if (count == 1 || columnRng.nextInt(count) == 0) {
                    picked = d;
                }
            } catch (Throwable e) {
                skip(e, d, runtime.data(), (int) realX, -1, (int) realZ, biome);
            }
        }

        return picked;
    }

    static void placeSurfaceSingle(IrisDecorator decorator,
                                   int x, int z, int realX, int height, int realZ,
                                   Hunk<NativeBlockState> data, RNG rng, PackRuntime runtime,
                                   boolean underwater, boolean caveSkipFluid, EngineMantle mantle) {
        if (height < 0 || height >= data.getHeight()) {
            return;
        }

        NativeBlockState bdx = data.get(x, height, z);
        NativeBlockState bd = decorator.pickBlockData(rng, runtime, realX, realZ);

        if (!IrisSpeleothems.isSpike(bd) && !underwater && !canGoOn(bd, bdx)
                && !decorator.isForcePlace() && decorator.getForceBlock() == null) {
            return;
        }

        if (decorator.getForceBlock() != null) {
            if (isBedrock(bdx) || caveSkipFluid && B.isFluid(bdx)) {
                return;
            }
            data.set(x, height, z, fixFacesForHunk(
                    decorator.getForceBlock().getBlockData(runtime.data()), data, x, z, realX, height, realZ, mantle));
        }

        if (!decorator.isForcePlace()) {
            if (decorator.getWhitelist() != null && !matchesPalette(decorator.getWhitelistArray(runtime.data()), bdx)) {
                return;
            }
            if (decorator.getBlacklist() != null && matchesPalette(decorator.getBlacklistArray(runtime.data()), bdx)) {
                return;
            }
        }

        if (!IrisSugarCane.canPlace(bd, data, x, height + 1, z, realX, realZ,
                mantle == null ? null : mantle.getEngine())) {
            return;
        }

        if (IrisSpeleothems.isSpike(bd)) {
            placeSingleSpike(bd, data, x, z, height + 1, true, underwater && !caveSkipFluid);
            return;
        }

        String half = bd == null ? null : IrisProceduralBlocks.propertyValue(bd, "half");
        if ("upper".equals(half) || "lower".equals(half)) {
            int lowerY = height + 1;
            int upperY = height + 2;
            if (!canPlaceTwoBlockPlant(data, x, z, lowerY, upperY, caveSkipFluid)) {
                return;
            }

            try {
                NativeBlockState upper = bd.withProperty("half", "upper");
                NativeBlockState lower = fixFacesForHunk(
                        bd.withProperty("half", "lower"),
                        data, x, z, realX, lowerY, realZ, mantle);
                data.set(x, lowerY, z, lower);
                data.set(x, upperY, z, IrisProceduralBlocks.normalizeWaterlogging(upper, data.get(x, upperY, z), true));
            } catch (Throwable e) {
                skip(e, decorator, runtime.data(), realX, lowerY, realZ, null);
            }
            return;
        }

        int targetY = height + 1;
        if (targetY < data.getHeight() && B.isAir(data.get(x, targetY, z))) {
            data.set(x, targetY, z, fixFacesForHunk(bd, data, x, z, realX, targetY, realZ, mantle));
        }
    }

    private static boolean isBedrock(NativeBlockState state) {
        return state != null && "minecraft:bedrock".equals(IrisProceduralBlocks.materialKey(state));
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

    static void placeSingleAt(IrisDecorator decorator, int x, int z,
                              int realX, int height, int realZ, Hunk<NativeBlockState> data,
                              RNG rng, PackRuntime runtime, boolean applyFixFaces, EngineMantle mantle) {
        NativeBlockState bd = decorator.pickBlockData(rng, runtime, realX, realZ);
        if (bd == null) {
            return;
        }
        if (!IrisSugarCane.canPlace(bd, data, x, height, z, realX, realZ,
                mantle == null ? null : mantle.getEngine())) {
            return;
        }
        if (IrisSpeleothems.isSpike(bd)) {
            if (height + 1 < data.getHeight() && allowsSurface(decorator, data.get(x, height + 1, z), runtime.data())) {
                placeSingleSpike(bd, data, x, z, height, false, false);
            }
            return;
        }
        if (applyFixFaces) {
            bd = fixFacesForHunk(bd, data, x, z, realX, height, realZ, mantle);
        }
        data.set(x, height, z, IrisProceduralBlocks.normalizeWaterlogging(bd, data.get(x, height, z), true));
    }

    static void placeStackUp(IrisDecorator decorator, int x, int z, int realX, int realZ,
                             int height, int max, Hunk<NativeBlockState> data,
                             RNG rng, PackRuntime runtime, PlaceOpts opts) {
        if (height < 0 || height >= data.getHeight()) {
            return;
        }

        NativeBlockState support = data.get(x, height, z);
        if (!allowsSurface(decorator, support, runtime.data())) {
            return;
        }
        int effectiveMax = opts.underwater ? Math.min(max, opts.fluidHeight - height) : max;
        int stack = computeStack(decorator, rng, realX, realZ, runtime, effectiveMax);
        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int y = height + 1 + i;
            if (y >= data.getHeight()) {
                break;
            }
            NativeBlockState existing = data.get(x, y, z);
            if (!canReplaceStackTarget(existing, opts.underwater)
                    || (opts.caveSkipFluid && B.isFluid(existing))) {
                break;
            }
            double threshold = stack == 1 ? 1.0 : ((double) i) / (stack - 1);
            boolean top = threshold >= decorator.getTopThreshold();
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = top
                        ? decorator.pickBlockDataTop(rng, runtime, realX, realZ)
                        : decorator.pickBlockData(rng, runtime, realX, realZ);
                sampledTop = top;
            }
            NativeBlockState block = sampledBlock;
            if (block == null) {
                break;
            }
            if (!IrisSugarCane.canPlace(block, data, x, y, z, realX, realZ,
                    opts.mantle == null ? null : opts.mantle.getEngine())) {
                break;
            }
            if (IrisSpeleothems.isSpike(block)) {
                if (!IrisSpeleothems.canPlace(block, data, x, z, y, true, opts.underwater)) {
                    break;
                }
                block = IrisSpeleothems.orient(block, existing, true);
                hasSpikes = true;
            } else if (i == 0 && !opts.underwater && !canGoOn(block, support)) {
                break;
            }
            data.set(x, y, z, IrisProceduralBlocks.normalizeWaterlogging(stackedVineBlock(block, stack, i), existing, true));
            placed++;
        }
        if (placed > 0 && placed < stack) {
            finishVineTip(data, x, z, height + placed);
        }
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(data, x, z, height + 1, placed, true);
        }
    }

    static void placeStackDown(IrisDecorator decorator, int x, int z, int realX, int realZ,
                               int height, int minHeight, Hunk<NativeBlockState> data,
                               RNG rng, PackRuntime runtime, int max, PlaceOpts opts, EngineMantle mantle) {
        if (height < 0 || height >= data.getHeight()) {
            return;
        }
        NativeBlockState support = height + 1 < data.getHeight() ? data.get(x, height + 1, z) : null;
        if (!allowsSurface(decorator, support, runtime.data())) {
            return;
        }
        int stack = computeStack(decorator, rng, realX, realZ, runtime, max);
        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int y = height - i;
            if (y < 0 || y < minHeight) {
                break;
            }
            NativeBlockState existing = data.get(x, y, z);
            if (!canReplaceStackTarget(existing, opts.underwater)
                    || (opts.caveSkipFluid && B.isFluid(existing))) {
                break;
            }
            double threshold = stack == 1 ? 1.0 : ((double) i) / (stack - 1);
            boolean top = threshold >= decorator.getTopThreshold();
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = top
                        ? decorator.pickBlockDataTop(rng, runtime, realX, realZ)
                        : decorator.pickBlockData(rng, runtime, realX, realZ);
                sampledTop = top;
            }
            NativeBlockState block = sampledBlock;
            if (block == null) {
                break;
            }
            if (!IrisSugarCane.canPlace(block, data, x, y, z, realX, realZ,
                    mantle == null ? null : mantle.getEngine())) {
                break;
            }
            if (IrisSpeleothems.isSpike(block)) {
                if (!IrisSpeleothems.canPlace(block, data, x, z, y, false, opts.underwater)) {
                    break;
                }
                block = IrisSpeleothems.orient(block, existing, false);
                hasSpikes = true;
            }
            block = stackedVineBlock(block, stack, i);
            data.set(x, y, z, fixFacesForHunk(block, data, x, z, realX, y, realZ, mantle));
            placed++;
        }
        if (placed > 0 && placed < stack) {
            finishVineTip(data, x, z, height - placed + 1);
        }
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(data, x, z, height, placed, false);
        }
    }

    static void placeFloatingSimple(IrisDecorator decorator,
                                    int xf, int zf, int realX, int realZ,
                                    int height, int max, Hunk<NativeBlockState> data,
                                    RNG rng, PackRuntime runtime, EngineMantle mantle) {
        if (!hasFloatingSurface(data, xf, height, zf)) {
            return;
        }
        NativeBlockState bd = decorator.pickBlockData(rng, runtime, realX, realZ);
        if (bd == null) {
            return;
        }
        if (!IrisSugarCane.canPlace(bd, data, xf, height + 1, zf, realX, realZ,
                mantle == null ? null : mantle.getEngine())) {
            return;
        }

        if (IrisSpeleothems.isSpike(bd)) {
            if (max > 1 && allowsSurface(decorator, data.get(xf, height, zf), runtime.data())) {
                placeSingleSpike(bd, data, xf, zf, height + 1, true, false);
            }
            return;
        }

        String half = IrisProceduralBlocks.propertyValue(bd, "half");
        if ("upper".equals(half) || "lower".equals(half)) {
            int lowerY = height + 1;
            int upperY = height + 2;
            if (max <= 2 || !canPlaceTwoBlockPlant(data, xf, zf, lowerY, upperY, false)) {
                return;
            }

            try {
                NativeBlockState upper = bd.withProperty("half", "upper");
                NativeBlockState lower = bd.withProperty("half", "lower");
                data.set(xf, lowerY, zf, IrisProceduralBlocks.normalizeWaterlogging(lower, data.get(xf, lowerY, zf), true));
                data.set(xf, upperY, zf, IrisProceduralBlocks.normalizeWaterlogging(upper, data.get(xf, upperY, zf), true));
            } catch (Throwable e) {
                skip(e, decorator, runtime.data(), realX, lowerY, realZ, null);
            }
            return;
        }

        if (max > 1 && height + 1 < data.getHeight()) {
            data.set(xf, height + 1, zf, IrisProceduralBlocks.normalizeWaterlogging(bd, data.get(xf, height + 1, zf), true));
        }
    }

    static int placeFloatingStacked(IrisDecorator decorator,
                                    int xf, int zf, int realX, int realZ,
                                    int height, int max, Hunk<NativeBlockState> data,
                                    RNG rng, PackRuntime runtime, EngineMantle mantle) {
        if (!hasFloatingSurface(data, xf, height, zf)) {
            return 0;
        }
        int stack = decorator.getHeight(rng, realX, realZ, runtime);
        if (decorator.isScaleStack()) {
            stack = Math.min((int) Math.ceil((double) max * ((double) stack / 100)), decorator.getAbsoluteMaxStack());
        } else {
            stack = Math.min(max, stack);
        }

        int placed = 0;
        boolean hasSpikes = false;
        NativeBlockState sampledBlock = null;
        boolean sampledTop = false;
        for (int i = 0; i < stack; i++) {
            int h = height + 1 + i;
            if (h >= height + max || h >= data.getHeight()) {
                break;
            }
            double threshold = stack == 1 ? 0.0 : ((double) i) / (stack - 1);
            boolean top = threshold >= decorator.getTopThreshold();
            if (sampledBlock == null || top != sampledTop) {
                sampledBlock = top
                        ? decorator.pickBlockDataTop(rng, runtime, realX, realZ)
                        : decorator.pickBlockData(rng, runtime, realX, realZ);
                sampledTop = top;
            }
            NativeBlockState bd = sampledBlock;
            if (bd == null) {
                break;
            }
            if (!IrisSugarCane.canPlace(bd, data, xf, h, zf, realX, realZ,
                    mantle == null ? null : mantle.getEngine())) {
                break;
            }
            if (IrisSpeleothems.isSpike(bd)) {
                if (!allowsSurface(decorator, data.get(xf, height, zf), runtime.data())
                        || !IrisSpeleothems.canPlace(bd, data, xf, zf, h, true, false)) {
                    break;
                }
                bd = IrisSpeleothems.orient(bd, data.get(xf, h, zf), true);
                hasSpikes = true;
            }
            bd = stackedVineBlock(bd, stack, i);
            data.set(xf, h, zf, IrisProceduralBlocks.normalizeWaterlogging(bd, data.get(xf, h, zf), true));
            placed++;
        }
        if (placed > 0 && placed < stack) {
            finishVineTip(data, xf, zf, height + placed);
        }
        if (hasSpikes) {
            IrisSpeleothems.finishColumn(data, xf, zf, height + 1, placed, true);
        }
        return placed;
    }

    private static boolean hasFloatingSurface(Hunk<NativeBlockState> data, int x, int height, int z) {
        if (height < 0 || height >= data.getHeight()) {
            return false;
        }
        NativeBlockState surface = data.get(x, height, z);
        return B.isSolid(surface);
    }

    static NativeBlockState fixFacesForHunk(NativeBlockState b, Hunk<NativeBlockState> hunk, int rX, int rZ,
                                              int x, int y, int z, EngineMantle mantle) {
        b = IrisProceduralBlocks.normalizeWaterlogging(b, hunk.get(rX, y, rZ), true);
        if (!B.isVineBlock(b)) {
            return b;
        }
        DecoratorPlatformHooks.FaceFixer fixer = DecoratorPlatformHooks.faceFixer();
        if (fixer != null) {
            return fixer.fixFaces(b, hunk, rX, rZ, x, y, z, mantle);
        }
        BlockData cloned = ((BlockData) b.nativeHandle()).clone();
        MultipleFacing data = (MultipleFacing) cloned;
        if (keepSupportedSides(data, VINE.equals(IrisProceduralBlocks.materialKey(b)), hunk, rX, rZ, x, y, z, mantle)) {
            return BukkitBlockState.of(cloned);
        }
        for (BlockFace f : data.getFaces()) {
            data.setFace(f, false);
        }

        boolean found = false;
        for (BlockFace f : Faces.CARTESIAN) {
            if (data.getAllowedFaces().contains(f) && sturdy(f, hunk, rX, rZ, x, y, z, mantle)) {
                found = true;
                data.setFace(f, true);
            }
        }
        if (!found) {
            BlockFace fallback = data.getAllowedFaces().contains(BlockFace.DOWN) ? BlockFace.DOWN : BlockFace.UP;
            if (data.getAllowedFaces().contains(fallback)) {
                data.setFace(fallback, true);
            }
        }
        return BukkitBlockState.of(cloned);
    }

    private static boolean keepSupportedSides(MultipleFacing data, boolean vine, Hunk<NativeBlockState> hunk,
                                              int rX, int rZ, int x, int y, int z, EngineMantle mantle) {
        boolean ceiling = sturdy(BlockFace.UP, hunk, rX, rZ, x, y, z, mantle);
        boolean side = false;
        for (BlockFace f : Faces.SIDES) {
            if (!data.getAllowedFaces().contains(f) || !data.hasFace(f)) {
                continue;
            }
            if (sturdy(f, hunk, rX, rZ, x, y, z, mantle) || vine && (ceiling || vineAboveCarries(f, hunk, rX, rZ, x, y, z, mantle))) {
                side = true;
            } else {
                data.setFace(f, false);
            }
        }
        if (!side) {
            return false;
        }
        if (data.getAllowedFaces().contains(BlockFace.UP)) {
            data.setFace(BlockFace.UP, ceiling);
        }
        if (data.getAllowedFaces().contains(BlockFace.DOWN) && data.hasFace(BlockFace.DOWN) && !sturdy(BlockFace.DOWN, hunk, rX, rZ, x, y, z, mantle)) {
            data.setFace(BlockFace.DOWN, false);
        }
        return true;
    }

    private static boolean sturdy(BlockFace f, Hunk<NativeBlockState> hunk, int rX, int rZ, int x, int y, int z, EngineMantle mantle) {
        int yy = y + f.getModY();
        BlockFace attached = f.getOppositeFace();
        if (mantle != null && sturdy(mantle.getMantle().get(x + f.getModX(), yy, z + f.getModZ(), NativeBlockState.class), attached)) {
            return true;
        }
        int xx = rX + f.getModX();
        int zz = rZ + f.getModZ();
        return xx >= 0 && xx <= 15 && zz >= 0 && zz <= 15 && yy >= 0 && yy < hunk.getHeight()
                && sturdy(hunk.get(xx, yy, zz), attached);
    }

    private static boolean sturdy(NativeBlockState state, BlockFace attached) {
        return state != null && ((BlockData) state.nativeHandle()).isFaceSturdy(attached, BlockSupport.FULL);
    }

    private static boolean vineAboveCarries(BlockFace f, Hunk<NativeBlockState> hunk, int rX, int rZ,
                                            int x, int y, int z, EngineMantle mantle) {
        if (mantle != null && carries(mantle.getMantle().get(x, y + 1, z, NativeBlockState.class), f)) {
            return true;
        }
        return y + 1 < hunk.getHeight() && carries(hunk.get(rX, y + 1, rZ), f);
    }

    private static boolean carries(NativeBlockState state, BlockFace f) {
        return state != null && state.nativeHandle() instanceof MultipleFacing facing
                && VINE.equals(IrisProceduralBlocks.materialKey(state)) && facing.hasFace(f);
    }

    static boolean canGoOn(NativeBlockState decorator, NativeBlockState surface) {
        if (!B.canPlaceOnto(decorator, surface)) {
            return false;
        }
        return IrisSugarCane.isSugarCane(decorator) || IrisSpeleothems.isSturdy(surface, true);
    }

    static boolean isValidShorelineSupport(IrisDecorator decorator, NativeBlockState decorant, NativeBlockState surface) {
        return surface != null
                && B.isSolid(surface)
                && (decorator.isForcePlace() || canGoOn(decorant, surface));
    }

    static boolean canReplaceStackTarget(NativeBlockState state, boolean allowFluid) {
        return B.isAir(state) || allowFluid && B.isFluid(state);
    }

    private static boolean canPlaceTwoBlockPlant(Hunk<NativeBlockState> data, int x, int z,
                                                 int lowerY, int upperY, boolean caveSkipFluid) {
        if (lowerY < 0 || upperY >= data.getHeight()) {
            return false;
        }

        NativeBlockState lower = data.get(x, lowerY, z);
        NativeBlockState upper = data.get(x, upperY, z);
        return B.isAir(lower) && B.isAir(upper)
                && (!caveSkipFluid || !B.isFluid(lower) && !B.isFluid(upper));
    }

    static int computeStack(IrisDecorator decorator, RNG rng, double realX, double realZ,
                                    PackRuntime runtime, int max) {
        return limitStack(decorator, decorator.getHeight(rng, realX, realZ, runtime), max);
    }

    static int limitStack(IrisDecorator decorator, int stack, int max) {
        return decorator.isScaleStack()
                ? Math.min((int) Math.ceil((double) max * ((double) stack / 100)), decorator.getAbsoluteMaxStack())
                : Math.min(max, stack);
    }

    static boolean allowsSurface(IrisDecorator decorator, NativeBlockState surface, IrisData data) {
        return decorator.isForcePlace()
                || (decorator.getWhitelist() == null || matchesPalette(decorator.getWhitelistArray(data), surface))
                && (decorator.getBlacklist() == null || !matchesPalette(decorator.getBlacklistArray(data), surface));
    }

    private static void placeSingleSpike(NativeBlockState spike, Hunk<NativeBlockState> data,
                                          int x, int z, int y, boolean upward, boolean allowWater) {
        if (!IrisSpeleothems.canPlace(spike, data, x, z, y, upward, allowWater)) {
            return;
        }
        NativeBlockState existing = data.get(x, y, z);
        data.set(x, y, z, IrisProceduralBlocks.normalizeWaterlogging(IrisSpeleothems.orient(spike, existing, upward), existing, true));
        IrisSpeleothems.finishColumn(data, x, z, y, 1, upward);
    }

    private static void finishVineTip(Hunk<NativeBlockState> data, int x, int z, int y) {
        NativeBlockState state = data.get(x, y, z);
        NativeBlockState tip = stackedVineBlock(state, 1, 0);
        if (tip != state) {
            data.set(x, y, z, tip);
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
            case WEEPING_VINES -> weepingVines == null ? weepingVines = B.getState(key) : weepingVines;
            case WEEPING_VINES_PLANT -> weepingVinesPlant == null ? weepingVinesPlant = B.getState(key) : weepingVinesPlant;
            case TWISTING_VINES -> twistingVines == null ? twistingVines = B.getState(key) : twistingVines;
            case TWISTING_VINES_PLANT -> twistingVinesPlant == null ? twistingVinesPlant = B.getState(key) : twistingVinesPlant;
            default -> state;
        };
    }

    private static final class Faces {
        private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
        private static final BlockFace[] CARTESIAN = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST,
                BlockFace.UP, BlockFace.DOWN};
    }
}
