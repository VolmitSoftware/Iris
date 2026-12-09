package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** Ground whitelist and blacklist, checked under the object origin or under its whole footprint. */
final class PlacementModuleGroundFilter implements PlacementModule {
    static final PlacementLifecycleDependency CHECK = new PlacementLifecycleDependency("validate.ground");
    private static final IrisBlockVector ORIGIN = new IrisBlockVector(0, 0, 0);
    private static final int ANCHOR_SCAN = 16;

    @Override
    public void install(PlacementLifecycleBuilder lifecycle) {
        lifecycle.add(CHECK, PlacementStage.VALIDATE, (context, state, ignored) -> {
            IrisObjectPlacement config = state.config;
            if (!config.groundFilterApplies()) {
                return;
            }
            ObjectGroundFilter filter = config.groundFilter();
            if (!accepts(context, state, filter, ORIGIN)) {
                state.reject("ground-filter");
                return;
            }
            if (!config.isGroundFilterFootprint()) {
                return;
            }
            for (IrisBlockVector offset : context.self.getFootprintOffsets()) {
                if (!accepts(context, state, filter, offset)) {
                    state.reject("ground-filter");
                    return;
                }
            }
        });
    }

    private static boolean accepts(PlacementContext context, PlacementState state, ObjectGroundFilter filter,
                                   IrisBlockVector offset) {
        IrisObjectPlacement config = state.config;
        IrisBlockVector column = IrisSurfaceSupport.transform(offset, config.getTranslate(), config.getRotation(),
                state.spinX, state.spinY, state.spinZ);
        int x = context.x + column.getBlockX();
        int z = context.z + column.getBlockZ();
        IObjectPlacer placer = context.placer;
        if (context.automatic) {
            int y = placer.getHighest(x, z, context.self.getLoader(), true);
            NativeBlockState ground = placer.getTerrain(x, y, z);
            return ground == null || filter.accepts(ground.isSolid() ? ground : null);
        }
        int step = state.ceilingHang || context.groundOverhead ? 1 : -1;
        int y = context.yv;
        for (int i = 0; i < ANCHOR_SCAN; i++) {
            NativeBlockState ground = placer.getTerrain(x, y, z);
            if (ground == null) {
                return true;
            }
            if (ground.isSolid()) {
                return filter.accepts(ground);
            }
            y += step;
        }
        return filter.accepts(null);
    }
}
