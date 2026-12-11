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

package art.arcane.iris.generation.stage;


import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.decoration.FloatingDecorator;
import art.arcane.iris.generation.decoration.IrisSeaSurfaceDecorator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.runtime.EngineDecorator;
import art.arcane.iris.generation.biome.FloatingBottomPaletteMode;
import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.world.history.FloatingBiomeOverlay;
import java.util.Optional;

import java.util.IdentityHashMap;

public class IrisFloatingChildBiomeModifier extends EngineAssignedModifier<NativeBlockState> {
    public static final long FLOATING_BASE_SEED_SALT = 0x5EED_F107_00F1B10CL;
    private static final Runnable NOOP_DECORATION_MISS = () -> {
    };
    private final RNG rng;
    private final FloatingIslandColumnPainter columnPainter;
    private final EngineDecorator seaSurfaceDecorator;

    private static boolean usesBottomPalette(IrisFloatingChildBiomes entry) {
        FloatingBottomPaletteMode mode = entry == null || entry.getBottomPaletteMode() == null ? FloatingBottomPaletteMode.DEPTH : entry.getBottomPaletteMode();
        return mode != FloatingBottomPaletteMode.DEPTH;
    }

    public IrisFloatingChildBiomeModifier(Engine engine) {
        super(engine, "FloatingChildBiomes");
        rng = new RNG(engine.getSeedManager().getTerrain() ^ 0x7EB0A73F1DCE514DL);
        columnPainter = new FloatingIslandColumnPainter(engine);
        seaSurfaceDecorator = new IrisSeaSurfaceDecorator(engine);
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch p = PrecisionStopwatch.start();
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();
        FloatingIslandSample.clearChunkMemo(runtime);

        for (int xf = 0; xf < 16; xf++) {
            for (int zf = 0; zf < 16; zf++) {
                int wx = x + xf;
                int wz = z + zf;
                IrisBiome parent = boundarySampler.parent(wx, wz);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, wx, wz, chunkHeight, baseSeed, runtime, boundarySampler);
                if (sample == null) {
                    continue;
                }

                int columnX = xf;
                int columnZ = zf;
                columnPainter.paint(parent, sample, wx, wz, chunkHeight, runtime,
                        (y, block) -> output.set(columnX, y, columnZ, block));

                if (complex.allowsNewDiscreteContentAt(wx, wz)) {
                    writeIslandSkyBiomes(
                            parent,
                            wx,
                            wz,
                            sample,
                            chunkHeight,
                            data,
                            context.getDimensionStackLayout(xf, zf),
                            context
                    );
                }
            }
        }

        getEngine().getMetrics().getTerrain().put(p.getMilliseconds());
    }

    public void decorateColumns(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();

        for (int xf = 0; xf < 16; xf++) {
            for (int zf = 0; zf < 16; zf++) {
                int wx = x + xf;
                int wz = z + zf;
                if (!complex.allowsNewDiscreteContentAt(wx, wz)) {
                    continue;
                }
                IrisBiome parent = boundarySampler.parent(wx, wz);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, wx, wz, chunkHeight, baseSeed, runtime, boundarySampler);
                if (sample == null) {
                    continue;
                }
                IrisFloatingChildBiomes entry = sample.entry;
                IrisBiome target = entry.getRealBiome(parent, data);

                if (!entry.isInheritDecorators() || target == null) {
                    continue;
                }

                int topY = sample.topY();
                int max = Math.max(1, chunkHeight - topY);
                if (topY + 1 < chunkHeight && !featureOwns(wx, topY, wz) && !featureOwns(wx, topY + 1, wz)) {
                    NativeBlockState above = output.get(xf, topY + 1, zf);
                    if (above == null || above.isAir()) {
                        try {
                            RNG colRng = rng.nextParallelRNG((int) FloatingIslandSample.columnSeed(baseSeed, wx, wz));
                            FloatingDecorator.decorateColumn(getEngine(), target, IrisDecorationPart.NONE, xf, zf, wx, wz, topY, max, output, colRng, NOOP_DECORATION_MISS);
                        } catch (Throwable e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "column", wx, topY, wz, target.getLoadKey());
                        }
                    }
                }

                Integer localFluidHeight = entry.getLocalFluidHeight();
                if (localFluidHeight != null && localFluidHeight > 0) {
                    int fluidCap = Math.min(sample.thickness - 1, localFluidHeight);
                    int fluidTopY = -1;
                    for (int k = 1; k <= fluidCap; k++) {
                        if (sample.solidMask[k]) {
                            continue;
                        }
                        int y = sample.islandBaseY + k;
                        if (y < 0 || y >= chunkHeight || featureOwns(wx, y, wz)) {
                            continue;
                        }
                        boolean hasSolidBelow = false;
                        for (int kb = k - 1; kb >= 0; kb--) {
                            if (sample.solidMask[kb]) {
                                hasSolidBelow = true;
                                break;
                            }
                        }
                        if (hasSolidBelow && y > fluidTopY) {
                            fluidTopY = y;
                        }
                    }
                    if (fluidTopY > 0 && fluidTopY + 1 < chunkHeight
                            && !featureOwns(wx, fluidTopY, wz) && !featureOwns(wx, fluidTopY + 1, wz)
                            && B.isAir(output.get(xf, fluidTopY + 1, zf))) {
                        try {
                            seaSurfaceDecorator.decorate(xf, zf, wx, wx + 1, wx - 1, wz, wz + 1, wz - 1, output, target, fluidTopY, chunkHeight);
                        } catch (Throwable e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "sea surface", wx, fluidTopY, wz, target.getLoadKey());
                        }
                    }
                }
            }
        }
    }

    private boolean featureOwns(int x, int y, int z) {
        return FloatingIslandColumnPainter.featureOwns(getEngine(), x, y, z);
    }

    private void writeIslandSkyBiomes(
            IrisBiome parent,
            int wx,
            int wz,
            FloatingIslandSample sample,
            int chunkHeight,
            IrisData data,
            DimensionStackLayout stackLayout,
            ChunkContext context
    ) {
        try {
            IdentityHashMap<IrisFloatingChildBiomes, FloatingBiome> matterByEntry = new IdentityHashMap<>();
            for (int k = 0; k <= sample.topIdx; k++) {
                if (!sample.solidMask[k]) {
                    continue;
                }
                int y = sample.islandBaseY + k;
                if (y < 0 || y >= chunkHeight || featureOwns(wx, y, wz)) {
                    continue;
                }
                if (!shouldWriteHostBiomeMarker(stackLayout, y)) {
                    continue;
                }
                IrisFloatingChildBiomes entry = sample.entryAt(k);
                FloatingBiome matter = matterByEntry.get(entry);
                if (matter == null) {
                    IrisBiome target = entry == null ? parent : entry.getRealBiome(parent, data);
                    if (target == null) {
                        continue;
                    }
                    matter = new FloatingBiome(createSkyBiome(target, wx, wz),
                            new FloatingBiomeOverlay.Identity(target.getLoadKey(),
                                    context.getRegion().get(wx & 15, wz & 15).getLoadKey()));
                    matterByEntry.put(entry, matter);
                }
                NativeBiome selected = matter.physical();
                TransitionGenerationPlan transition = context.getComplex().getTransitionGenerationPlan();
                if (transition != null) {
                    Optional<String> historical = transition.historicalPhysicalBiomeKeyAt(wx, y + getEngine().getMinHeight(), wz);
                    if (historical.isPresent()) {
                        selected = IrisPlatforms.get().registries().biome(historical.get());
                    }
                }
                context.setNaturalBiome(wx & 15, y, wz & 15, selected);
                context.floatingBiomes(chunkHeight).record(wx & 15, y, wz & 15, matter.identity());
            }
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "floating sky biome", "column", wx, sample.topY(), wz, parent.getLoadKey());
        }
    }

    static boolean shouldWriteHostBiomeMarker(DimensionStackLayout stackLayout, int y) {
        return stackLayout == null || !stackLayout.isHostFeatureProtectedY(y);
    }

    private NativeBiome createSkyBiome(IrisBiome target, int wx, int wz) {
        if (target.isCustom()) {
            IrisBiomeCustom custom = target.getCustomBiome(rng, getEngine(), wx, 0, wz);
            String resourceKey = getEngine().getData().customBiomeResourceKey(
                    getEngine().getDimension(),
                    custom
            );
            return IrisPlatforms.get().registries().biome(resourceKey);
        }

        return IrisPlatforms.get().registries().biome(target.getSkyBiomeKey(rng, getEngine(), wx, 0, wz));
    }

    private record FloatingBiome(NativeBiome physical, FloatingBiomeOverlay.Identity identity) {
    }

}
