package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.decoration.IrisSurfaceDecorator;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.underground.CavePolicies;
import art.arcane.iris.generation.hydrology.underground.CavePolicy;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.List;

/** Grows the plants of cave pools once the pools and the cave floor around them are in place. */
final class CavePoolPlants {
    private static final long SALT = 0x43415645504c4eL;
    private static final int HEADROOM = 32;

    private final long seed;
    private final RNG rng;
    private final HydrologyVegetation vegetation;
    private final PackRuntime runtime;
    private final Settings settings;

    interface Settings {
        CavePolicy.Plants at(int x, int y, int z);
    }

    CavePoolPlants(long seed, Engine engine, PackRuntime runtime, Settings settings) {
        this.seed = seed ^ SALT;
        this.rng = new RNG(this.seed);
        this.vegetation = new HydrologyVegetation(this.seed, engine);
        this.runtime = runtime;
        this.settings = settings;
    }

    static void grow(Engine engine, IrisComplex complex, Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, int blockX, int blockZ) {
        CavePolicies policies = terrain.hasHydrology() ? complex.getHydrologyRuntime().cavePolicies() : null;
        if (policies == null || !policies.planted()) {
            return;
        }
        new CavePoolPlants(engine.getSeedManager().getDecorator(), engine, PackRuntime.of(engine), (x, y, z) -> {
            CavePolicy policy = policies.at(painted(terrain, x & 15, y, z & 15), engine.getCaveBiomeBelowSurface(x, y, z),
                    complex.getRegionStream().get(x, z));
            return policy == null || policy.pools() == null ? CavePolicy.Plants.NONE : policy.pools().plants();
        }).grow(output, terrain, blockX, blockZ);
    }

    /** The biome a named cave gave the air over this pool cell. A cut pool lies under rock that was never part of the cave. */
    static String painted(CaveTerrainSnapshot terrain, int localX, int y, int localZ) {
        for (int above = 0; above <= IrisCavePoolPolicy.MAX_CUT + 1; above++) {
            MatterCavern cavern = terrain.cavern(localX, y + above, localZ);
            if (cavern != null) {
                return cavern.getCustomBiome();
            }
        }
        return "";
    }

    void grow(Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, int blockX, int blockZ) {
        terrain.forEachCell((localX, y, localZ, cavern, cell) -> {
            if (cell == null) {
                return;
            }
            HydrologyCaveCell above = terrain.hydrology(localX, y + 1, localZ);
            if (cell.action() == HydrologyCaveAction.POOL_SOURCE) {
                if (above == null || above.action() != HydrologyCaveAction.POOL_SOURCE) {
                    water(output, localX, y, localZ, blockX + localX, blockZ + localZ, above != null && above.block() != null);
                }
            } else if (shore(cell, above) && B.isAir(output.getRaw(localX, y + 1, localZ))) {
                CavePolicy.Plants plants = settings.at(blockX + localX, y, blockZ + localZ);
                if (!plants.surface().empty()) {
                    vegetation.decorate(output, localX, localZ, blockX + localX, blockZ + localZ, WaterRole.SHORE, new Level(y, y, plants), runtime);
                }
            }
        });
    }

    /** The wall of a pool, seen from above. Shells of grottos and the banks inside a crevasse look alike but hold no pool. */
    private static boolean shore(HydrologyCaveCell cell, HydrologyCaveCell above) {
        return (cell.action() == HydrologyCaveAction.SEAL_GUARD || cell.action() == HydrologyCaveAction.POOL_LINING)
                && !HydrologyCaveCell.SEA_FLUID.equals(cell.fluidProfileKey())
                && (above == null || above.action() == HydrologyCaveAction.POOL_AIR);
    }

    private void water(Hunk<NativeBlockState> output, int localX, int top, int localZ, int x, int z, boolean covered) {
        if (!output.getRaw(localX, top, localZ).isWater()) {
            return;
        }
        CavePolicy.Plants plants = settings.at(x, top, z);
        if (!plants.floor().isEmpty()) {
            try {
                bed(output, localX, top, localZ, x, z, covered, plants.floor());
            } catch (Throwable e) {
                GenerationFailures.skipPlacement(e, "cave pool plant", "hydrologyPolicy.cavePools.decorators", x, top, z, "none");
            }
        }
        if (!covered && !plants.surface().empty()) {
            vegetation.decorate(output, localX, localZ, x, z, WaterRole.POND, new Level(top - 1, top, plants), runtime);
        }
    }

    private void bed(Hunk<NativeBlockState> output, int localX, int top, int localZ, int x, int z, boolean covered, List<IrisDecorator> floor) {
        int bottom = top;
        while (bottom > 1 && output.getRaw(localX, bottom - 1, localZ).isWater()) {
            bottom--;
        }
        NativeBlockState support = output.getRaw(localX, bottom - 1, localZ);
        IrisDecorator decorator = B.isSolid(support) ? pick(floor, x, z) : null;
        NativeBlockState first = decorator == null || !accepts(decorator, support) ? null : decorator.pickBlockData(rng, runtime, x, z);
        if (first == null) {
            return;
        }
        int depth = top - bottom + 1;
        boolean emergent = !covered && emergent(first);
        int room = emergent ? depth + air(output, localX, top + 1, localZ) : Math.max(1, depth - 1);
        String half = IrisProceduralBlocks.propertyValue(first, "half");
        if ("lower".equals(half) || "upper".equals(half)) {
            if (room >= 2) {
                place(output, localX, bottom, localZ, first.withProperty("half", "lower"));
                place(output, localX, bottom + 1, localZ, first.withProperty("half", "upper"));
            }
            return;
        }
        int stack = decorator.isStacking() ? stack(decorator, x, z, room) : 1;
        for (int index = 0; index < stack; index++) {
            boolean tip = (stack == 1 ? 1D : (double) index / (stack - 1)) >= decorator.getTopThreshold();
            NativeBlockState block = tip ? decorator.pickBlockDataTop(rng, runtime, x, z) : first;
            if (block == null || bottom + index > top && !emergent(block)) {
                return;
            }
            place(output, localX, bottom + index, localZ, block);
        }
    }

    private int stack(IrisDecorator decorator, int x, int z, int room) {
        int height = decorator.getHeight(rng, x, z, runtime);
        return decorator.isScaleStack() ? Math.min((int) Math.ceil(room * (height / 100D)), decorator.getAbsoluteMaxStack()) : Math.min(room, height);
    }

    /** Whether the plant also lives in air. Coral and sea pickles can hold water too, but dry out above it. */
    private static boolean emergent(NativeBlockState block) {
        return IrisProceduralBlocks.hasProperty(block, "waterlogged")
                && !IrisSurfaceDecorator.isAquaticPlacement(block.withProperty("waterlogged", "false"));
    }

    private static int air(Hunk<NativeBlockState> output, int localX, int from, int localZ) {
        int air = 0;
        while (air < HEADROOM && from + air < output.getHeight() && B.isAir(output.getRaw(localX, from + air, localZ))) {
            air++;
        }
        return air;
    }

    private static void place(Hunk<NativeBlockState> output, int localX, int y, int localZ, NativeBlockState block) {
        output.setRaw(localX, y, localZ, IrisProceduralBlocks.normalizeWaterlogging(block, output.getRaw(localX, y, localZ), true));
    }

    private IrisDecorator pick(List<IrisDecorator> floor, int x, int z) {
        IrisDecorator picked = null;
        int count = 0;
        for (IrisDecorator decorator : floor) {
            if (decorator.passesChanceGate(rng, x, z, runtime) && CellHash.unit(CellHash.mix(seed, count, x, z)) * ++count < 1D) {
                picked = decorator;
            }
        }
        return picked;
    }

    private boolean accepts(IrisDecorator decorator, NativeBlockState support) {
        return decorator.isForcePlace()
                || (decorator.getWhitelist() == null || lists(decorator.getWhitelistArray(runtime.data()), support))
                && (decorator.getBlacklist() == null || !lists(decorator.getBlacklistArray(runtime.data()), support));
    }

    private static boolean lists(NativeBlockState[] palette, NativeBlockState support) {
        for (NativeBlockState state : palette) {
            if (support.matches(state)) {
                return true;
            }
        }
        return false;
    }

    /** A pool is level and still, so every column around this one looks the same. */
    private record Level(int ground, int head, CavePolicy.Plants plants) implements HydrologyVegetation.Water {
        @Override
        public int ground(int x, int z) {
            return ground;
        }

        @Override
        public int head(int x, int z) {
            return head;
        }

        @Override
        public double slope(int x, int z) {
            return 0D;
        }

        @Override
        public HydrologyVegetation.Decorators decorators(int x, int z) {
            return plants.surface();
        }
    }
}
