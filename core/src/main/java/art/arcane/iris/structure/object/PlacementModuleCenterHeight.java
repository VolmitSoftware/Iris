package art.arcane.iris.structure.object;

public final class PlacementModuleCenterHeight implements PlacementModule {
    static final PlacementLifecycleDependency SETTLED = new PlacementLifecycleDependency("center.settled");

    @Override
    public void install(PlacementLifecycleBuilder lifecycle) {
        PlacementModuleAnchor.install(lifecycle, PlacementModuleCenterHeight::sample);
        lifecycle.add(SETTLED, PlacementStage.HEIGHT, PlacementModuleCenterHeight::settle, PlacementModuleAnchor.POSITIONED);
    }

    private static void sample(PlacementContext context, PlacementState state, Void ignored) {
        state.y = (context.caveResult != null ? context.caveResult.getSurface() : state.placer.getHighest(context.x, context.z, context.self.getLoader(), state.config.isUnderwater())) + state.rty;
        if (!state.config.isForcePlace()) {
            if (PlacementModuleSurfaceSupport.rejectsAnchor(context, state, context.x, state.y, context.z)) {
                state.reject("carving-anchor");
            }
        }
    }

    /** Vacuum modes bend the ground to the object instead, and trees grow their roots down. */
    private static void settle(PlacementContext context, PlacementState state, Void ignored) {
        if (context.automatic && context.caveResult == null && context.self.getRecipe() != null
                && context.self.getTreeGrounding() == null && !state.config.isFromBottom()
                && state.config.getMode() == ObjectPlaceMode.CENTER_HEIGHT) {
            state.settled = SettledParts.of(context, state);
            state.sunken = state.config.isUnderwater() && !state.config.isForcePlace();
            if (state.sunken && state.settled != null && state.settled.mostlyLeftOut()) {
                state.reject("sea-floor");
            }
        }
    }
}
