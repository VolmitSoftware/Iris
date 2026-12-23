package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisCavePools;
import art.arcane.iris.generation.hydrology.config.IrisCrevasseBottom;
import art.arcane.iris.generation.hydrology.config.IrisCrevasses;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** Limits on the cave part of a hydrology policy. The engine throws on the first problem, the pack validator lists them all. */
public final class CavePolicyChecks {
    private final String path;
    private final IrisData data;
    private final Consumer<String> problems;
    private boolean clean = true;

    private CavePolicyChecks(String path, IrisData data, Consumer<String> problems) {
        this.path = path;
        this.data = data;
        this.problems = problems;
    }

    /** Without data, or before a platform is bound, the blocks themselves go unchecked. */
    public static void check(String path, IrisHydrologyPolicy policy, IrisHydrologyPolicy dimension, IrisCavePools base, IrisData data,
                             Consumer<String> problems) {
        if (policy.getCavePools() != null) {
            new CavePolicyChecks(path + ".cavePools", data, problems)
                    .pools(policy.getCavePools(), dimension == null ? null : dimension.getCavePools(), base);
        }
        if (policy.getCrevasses() != null) {
            new CavePolicyChecks(path + ".crevasses", data, problems).crevasses(policy.getCrevasses());
        }
    }

    private void pools(IrisCavePoolPolicy pools, IrisCavePoolPolicy dimension, IrisCavePools base) {
        within("density", pools.getDensity(), IrisCavePoolPolicy.MIN_DENSITY, IrisCavePoolPolicy.MAX_DENSITY);
        within("streamChance", pools.getStreamChance(), (int) HydrologySettings.MIN_CAVE_POOL_CHANCE, (int) HydrologySettings.MAX_CAVE_POOL_CHANCE);
        within("minArea", pools.getMinArea(), 1, HydrologySettings.MAX_CAVE_POOL_AREA);
        within("maxArea", pools.getMaxArea(), 1, HydrologySettings.MAX_CAVE_POOL_AREA);
        within("maxDepth", pools.getMaxDepth(), HydrologySettings.MIN_CAVE_POOL_DEPTH, IrisCavePoolPolicy.MAX_DEPTH);
        range("radius", pools.getRadius(), HydrologySettings.MIN_CAVE_POOL_RADIUS, HydrologySettings.MAX_CAVE_POOL_RADIUS,
                ": with its walls a pool of radius " + HydrologySettings.MAX_CAVE_POOL_RADIUS + " fills the three by three chunks it may write to");
        range("freeboard", pools.getFreeboard(), 0, Integer.MAX_VALUE, "");
        within("cut", pools.getCut(), IrisCavePoolPolicy.MIN_CUT, IrisCavePoolPolicy.MAX_CUT);
        within("steps", pools.getSteps(), IrisCavePoolPolicy.MIN_STEPS, IrisCavePoolPolicy.MAX_STEPS);
        within("rimWidth", pools.getRimWidth(), IrisCavePoolPolicy.MIN_RIM_WIDTH, IrisCavePoolPolicy.MAX_RIM_WIDTH);
        within("crustCover", pools.getCrustCover(), IrisCavePoolPolicy.MIN_COVER, IrisCavePoolPolicy.MAX_COVER);
        solid("bed", pools.getBed());
        solid("rim", pools.getRim());
        solid("crust", pools.getCrust());
        if (pools.getDecorators() != null) {
            try {
                if (data != null && IrisPlatforms.isBound()) {
                    CavePolicy.Plants.compile(pools.getDecorators(), data, path + ".decorators");
                } else {
                    HydrologySettings.requireDecorators(pools.getDecorators(), path + ".decorators");
                }
            } catch (IllegalArgumentException refused) {
                add(refused.getMessage());
            }
        }
        if (!clean) {
            return;
        }
        int minArea = effective(pools, dimension, IrisCavePoolPolicy::getMinArea, base.getMinArea());
        int maxArea = effective(pools, dimension, IrisCavePoolPolicy::getMaxArea, base.getMaxArea());
        if ((pools.getMinArea() != null || pools.getMaxArea() != null) && minArea > maxArea) {
            problem("minArea " + minArea + " is above maxArea " + maxArea);
        }
        int maxDepth = effective(pools, dimension, IrisCavePoolPolicy::getMaxDepth, base.getMaxDepth());
        List<Integer> freeboard = effective(pools, dimension, IrisCavePoolPolicy::getFreeboard, base.getFreeboard());
        if ((pools.getMaxDepth() != null || pools.getFreeboard() != null) && freeboard.get(1) >= maxDepth) {
            problem("freeboard max " + freeboard.get(1) + " must stay below maxDepth " + maxDepth);
        }
        int cut = effective(pools, dimension, IrisCavePoolPolicy::getCut, IrisCavePoolPolicy.MIN_CUT);
        if ((pools.getSteps() != null || pools.getCut() != null) && cut == 0
                && effective(pools, dimension, IrisCavePoolPolicy::getSteps, IrisCavePoolPolicy.MIN_STEPS) > 1) {
            problem("steps needs a cut of 1 or more: each step stands cut blocks above the last");
        }
    }

    private void crevasses(IrisCrevasses crevasses) {
        within("chance", crevasses.getChance(), IrisCrevasses.MIN_CHANCE, IrisCrevasses.MAX_CHANCE);
        required("length", crevasses.getLength(), IrisCrevasses.MIN_LENGTH, IrisCrevasses.MAX_LENGTH);
        required("width", crevasses.getWidth(), IrisCrevasses.MIN_WIDTH, IrisCrevasses.MAX_WIDTH);
        required("depth", crevasses.getDepth(), IrisCrevasses.MIN_DEPTH, IrisCrevasses.MAX_DEPTH);
        within("forkChance", crevasses.getForkChance(), IrisCrevasses.MIN_CHANCE, IrisCrevasses.MAX_CHANCE);
        within("lidCover", crevasses.getLidCover(), IrisCrevasses.MIN_CHANCE, IrisCrevasses.MAX_CHANCE);
        solid("lid", crevasses.getLid());
        solid("walls", crevasses.getWalls());
        IrisCrevasseBottom bottom = crevasses.getBottom();
        if (bottom == null) {
            problem("bottom is null; leave it out for a plain floor");
            return;
        }
        required("bottom.depth", bottom.getDepth(), IrisCrevasseBottom.MIN_DEPTH, IrisCrevasseBottom.MAX_DEPTH);
        blocks("bottom.fill", bottom.getFill(), "a fluid, air or a block that falls; name a fluid profile in bottom.fluid instead",
                state -> !flows(state));
        solid("bottom.floor", bottom.getFloor());
        if (bottom.getFluid() != null && bottom.getFill() != null) {
            problem("bottom names both a fluid and a fill; keep one of them");
        }
        if (clean && crevasses.getDepth().get(0) * CaveCrevasses.RUN_PER_DEPTH > crevasses.getLength().get(0)) {
            problem("depth min " + crevasses.getDepth().get(0) + " needs a length min of "
                    + (int) Math.ceil(crevasses.getDepth().get(0) * CaveCrevasses.RUN_PER_DEPTH) + " or more: one end of a crack slopes out");
        }
        if (clean && (bottom.getFluid() != null || bottom.getFill() != null)
                && bottom.getDepth().get(1) > crevasses.getDepth().get(0) - CaveCrevasses.OPEN_ABOVE_FILL) {
            problem("bottom.depth max " + bottom.getDepth().get(1) + " must stay at least " + CaveCrevasses.OPEN_ABOVE_FILL
                    + " below the depth min " + crevasses.getDepth().get(0));
        }
    }

    private static <T> T effective(IrisCavePoolPolicy own, IrisCavePoolPolicy dimension, Function<IrisCavePoolPolicy, T> field, T base) {
        T value = field.apply(own);
        T inherited = value != null || dimension == null ? value : field.apply(dimension);
        return inherited == null ? base : inherited;
    }

    private void within(String field, Number value, int min, int max) {
        if (value != null && !(value.doubleValue() >= min && value.doubleValue() <= max)) {
            problem(field + " must stay within " + min + ".." + max + ", got " + value);
        }
    }

    private void required(String field, List<Integer> range, int min, int max) {
        if (range == null) {
            problem(field + " must be written as [min, max]");
        } else {
            range(field, range, min, max, "");
        }
    }

    private void range(String field, List<Integer> range, int min, int max, String why) {
        if (range == null) {
            return;
        }
        if (range.size() != 2 || range.stream().anyMatch(Objects::isNull)) {
            problem(field + " must be written as [min, max]");
        } else if (range.get(0) > range.get(1)) {
            problem(field + " has its min above its max, got " + range);
        } else if (range.get(0) < min || range.get(1) > max) {
            problem(field + (max == Integer.MAX_VALUE ? " must not go below " + min : " must stay within " + min + ".." + max) + ", got " + range + why);
        }
    }

    private void solid(String field, IrisMaterialPalette palette) {
        blocks(field, palette, "not a solid block that stays in place", CavePolicyChecks::holds);
    }

    private void blocks(String field, IrisMaterialPalette palette, String refusal, Function<NativeBlockState, Boolean> accepted) {
        if (palette == null) {
            return;
        }
        if (palette.getPalette() == null || palette.getPalette().isEmpty() || palette.isFallbackPalette()) {
            problem(field + " has no blocks: its palette is empty; write it as {\"palette\": [{\"block\": \"minecraft:packed_ice\"}]}");
            return;
        }
        if (data == null || !IrisPlatforms.isBound()) {
            return;
        }
        for (int index = 0; index < palette.getPalette().size(); index++) {
            IrisBlockData block = palette.getPalette().get(index);
            NativeBlockState state = block.getBlockData(data);
            // Older servers lack some blocks. The pool or crack then does without them.
            if (state != null && !state.isAir() && !accepted.apply(state)) {
                problem(field + ".palette[" + index + "] names '" + block.getBlock() + "', which is " + refusal);
            }
        }
    }

    /** Whether a block can stand in a wall, on a pool or over a crack. */
    public static boolean holds(NativeBlockState state) {
        return state != null && !state.isAir() && state.isSolid() && !flows(state) && !state.isWaterLogged();
    }

    /** Whether a block runs or falls out of the place it is put in. */
    public static boolean flows(NativeBlockState state) {
        return state.isFluid() || IrisProceduralBlocks.isGravityAffected(state);
    }

    private void problem(String problem) {
        add(path + "." + problem);
    }

    private void add(String problem) {
        clean = false;
        problems.accept(problem);
    }
}
