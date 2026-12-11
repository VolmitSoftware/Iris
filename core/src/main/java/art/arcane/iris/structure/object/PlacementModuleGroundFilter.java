package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Ground whitelist and blacklist, checked on the block the object rests on: under its origin, or under every
 * column of its footprint. Objects that rest on a fluid surface check the fluid itself. A warped footprint is
 * checked again once the final height is known, on the columns the warp moves each block to.
 */
final class PlacementModuleGroundFilter implements PlacementModule {
    static final PlacementLifecycleDependency CHECK = new PlacementLifecycleDependency("validate.ground");
    static final PlacementLifecycleDependency WARPED = new PlacementLifecycleDependency("ground.warped");
    private static final IrisBlockVector ORIGIN = new IrisBlockVector(0, 0, 0);
    private static final int ANCHOR_SCAN = 16;

    private final PlacementLifecycleDependency settled;

    /** @param settled the last step that moves the object's height before blocks are written */
    PlacementModuleGroundFilter(PlacementLifecycleDependency settled) {
        this.settled = settled;
    }

    @Override
    public void install(PlacementLifecycleBuilder lifecycle) {
        lifecycle.add(CHECK, PlacementStage.VALIDATE, PlacementModuleGroundFilter::checkFootprint);
        lifecycle.add(WARPED, PlacementStage.BEFORE_BLOCKS, PlacementModuleGroundFilter::checkWarped,
                PlacementModuleAnchor.FINAL_HEIGHT, settled);
    }

    private static void checkFootprint(PlacementContext context, PlacementState state, Void ignored) {
        IrisObjectPlacement config = state.config;
        if (!config.groundFilterApplies()) {
            return;
        }
        ObjectGroundFilter filter = config.groundFilter();
        config.auditGroundFilter(filter);
        IrisBlockVector origin = column(state, ORIGIN);
        int originX = context.x + origin.getBlockX();
        int originZ = context.z + origin.getBlockZ();
        if (!accepts(context, state, filter, originX, originZ)) {
            state.reject("ground-filter");
            return;
        }
        if (!config.isGroundFilterFootprint()) {
            return;
        }
        LongOpenHashSet checked = new LongOpenHashSet();
        checked.add(key(originX, originZ));
        for (IrisBlockVector offset : context.self.getFootprintOffsets()) {
            IrisBlockVector column = column(state, offset);
            int x = context.x + column.getBlockX();
            int z = context.z + column.getBlockZ();
            if (checked.add(key(x, z)) && !accepts(context, state, filter, x, z)) {
                state.reject("ground-filter");
                return;
            }
        }
        state.groundColumns = checked;
    }

    /** Runs the block pass's own warp on every block, so whatever range the warp style has, each landing column is checked. */
    private static void checkWarped(PlacementContext context, PlacementState state, Void ignored) {
        IrisObjectPlacement config = state.config;
        if (!config.isGroundFilterFootprint() || !config.groundFilterApplies()) {
            return;
        }
        PlacementWarp warp = PlacementWarp.of(context, state);
        if (warp == null) {
            return;
        }
        PlacementModuleBlocks.bake(context, state);
        ObjectPlacementBake bake = state.bake;
        PlacementPalette palette = state.palette;
        double[] exact = bake.exact(context.self, state.spin);
        ObjectGroundFilter filter = config.groundFilter();
        LongOpenHashSet checked = state.groundColumns == null ? new LongOpenHashSet() : state.groundColumns;
        // These columns were not read before the lifecycle's final-answer check, so they are checked here before bore writes.
        long revision = ProvisionalSampling.revision();
        boolean accepted = true;
        for (int index = 0; index < bake.count() && accepted; index++) {
            PlacementPalette.Facts facts = palette.facts(bake.paletteIndex(index));
            if (facts.rotated() == null || facts.air()) {
                continue;
            }
            double exactX = exact[index * 3];
            double exactY = exact[index * 3 + 1];
            double exactZ = exact[index * 3 + 2];
            int x = warp.x(context.x + bake.offsetX(index), exactX, exactY, exactZ, context.x, state.y, context.z);
            int z = warp.z(context.z + bake.offsetZ(index), exactX, exactY, exactZ, context.x, state.y, context.z);
            accepted = !checked.add(key(x, z)) || accepts(context, state, filter, x, z);
        }
        PlacementLifecycle.requireFinalAnswers(context, revision);
        if (!accepted) {
            state.reject("ground-filter");
        }
    }

    private static IrisBlockVector column(PlacementState state, IrisBlockVector offset) {
        IrisObjectPlacement config = state.config;
        return IrisSurfaceSupport.transform(offset, config.getTranslate(), config.getRotation(),
                state.spinX, state.spinY, state.spinZ);
    }

    private static long key(int x, int z) {
        return (((long) x) << 32) | (z & 0xFFFFFFFFL);
    }

    private static boolean accepts(PlacementContext context, PlacementState state, ObjectGroundFilter filter, int x, int z) {
        IrisObjectPlacement config = state.config;
        IObjectPlacer placer = context.placer;
        if (context.automatic) {
            // Same fluid rule as the height modules, so the sampled block is the one the object rests on.
            int y = placer.getHighest(x, z, context.self.getLoader(), config.isUnderwater());
            NativeBlockState ground = placer.getTerrain(x, y, z);
            if (ground == null) {
                return blind(placer);
            }
            return filter.accepts(ground.isSolid() || ground.isFluid() ? ground : null);
        }
        boolean up = state.ceilingHang || context.groundOverhead;
        boolean floats = !up && config.isOnwater() && !config.isUnderwater();
        int step = up ? 1 : -1;
        int reach = ANCHOR_SCAN + Math.max(0, up ? state.bounds.maxY() : -state.bounds.minY());
        int y = context.yv;
        for (int i = 0; i < reach; i++) {
            NativeBlockState ground = placer.getTerrain(x, y, z);
            if (ground == null) {
                return blind(placer);
            }
            if (ground.isSolid() || (floats && ground.isFluid())) {
                return filter.accepts(ground);
            }
            y += step;
        }
        return filter.accepts(null);
    }

    /** A placer that cannot report terrain lets the placement through; say so once per placer type. */
    private static boolean blind(IObjectPlacer placer) {
        Class<?> type = placer.getClass();
        String name = type.getSimpleName().isEmpty() ? type.getName() : type.getSimpleName();
        IrisLogging.warnOnce("ground-filter.blind:" + type.getName(),
                () -> "Ground filter skipped: " + name + " cannot report terrain");
        return true;
    }
}
