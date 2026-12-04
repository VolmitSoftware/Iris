package art.arcane.iris.structure.object;

import art.arcane.iris.generation.decoration.IrisStiltSettings;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** Repeats the object's stilt layer down to the ground or up into the ceiling; cave placements seat on the carve and fill with rock. */
public final class PlacementModuleStilt implements PlacementModule {
    static final PlacementLifecycleDependency FILL = new PlacementLifecycleDependency("stilt.fill");
    static final PlacementLifecycleDependency SEAT = new PlacementLifecycleDependency("stilt.cave-seat");

    private static final int CAVE_SEAT_REACH = 16;
    private static final int NO_GROUND = -1;

    private final boolean fast;
    private final Mode mode;

    public enum Mode {
        DEFAULT, CENTER, MIN, ERODE, ORGANIC, CEILING
    }

    private record StiltLayers(int lowest, int highest) {
        boolean isEmpty() {
            return lowest == Integer.MAX_VALUE;
        }
    }

    public PlacementModuleStilt(Mode mode, boolean fast) {
        this.mode = mode;
        this.fast = fast;
    }

    @Override
    public void install(PlacementLifecycleBuilder lifecycle) {
        PlacementModule height = switch (mode) {
            case CENTER, ORGANIC, CEILING -> new PlacementModuleCenterHeight();
            case MIN -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MIN, fast);
            case DEFAULT, ERODE -> new PlacementModuleHeight(PlacementModuleHeight.Mode.MAX, fast);
        };
        height.install(lifecycle);
        if (mode == Mode.ORGANIC || mode == Mode.CEILING) {
            lifecycle.add(SEAT, PlacementStage.BEFORE_BLOCKS, this::seat, PlacementModuleAnchor.FINAL_HEIGHT);
        }
        lifecycle.add(FILL, PlacementStage.AFTER_BLOCKS, this::fill, PlacementModuleAnchor.HEIGHT,
                PlacementModuleBlocks.COMPLETE, PlacementModuleTreeGrounding.ROOTS);
    }

    private static StiltLayers stiltLayers(ObjectPlacementBake bake, PlacementPalette palette) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int index = 0; index < bake.count(); index++) {
            if (palette.stiltLayer(bake.paletteIndex(index))) {
                int layer = bake.layerY(index);
                lowest = Math.min(lowest, layer);
                highest = Math.max(highest, layer);
            }
        }
        return new StiltLayers(lowest, highest);
    }

    private void seat(PlacementContext context, PlacementState state, Void ignored) {
        if (state.grounding != null || state.placer.caveCell(context.x, state.y, context.z) == null) {
            return;
        }
        PlacementModuleBlocks.bake(context, state);
        ObjectPlacementBake bake = state.bake;
        PlacementPalette palette = state.palette;
        StiltLayers layers = stiltLayers(bake, palette);
        if (layers.isEmpty()) {
            return;
        }
        boolean up = mode == Mode.CEILING;
        int targetLayer = up ? layers.highest() : layers.lowest();
        IrisStiltSettings settings = state.config.getStiltSettings();
        int reach = Math.max(CAVE_SEAT_REACH, settings != null ? settings.getOrganicMaxScan() : 0);
        boolean underwater = state.config.isUnderwater();
        boolean rock = dominantRock(bake, palette, targetLayer) != null;
        boolean trunk = false;
        for (int index = 0; !rock && !trunk && index < bake.count(); index++) {
            int entry = bake.paletteIndex(index);
            trunk = bake.layerY(index) == targetLayer && palette.shouldStilt(entry) && IrisObjectShaping.isTrunk(palette.stiltDefault(entry));
        }
        int closest = NO_GROUND;
        boolean candidates = false;
        boolean buried = false;
        boolean exposed = false;
        for (int index = 0; index < bake.count() && closest != 0; index++) {
            if (bake.layerY(index) != targetLayer || !palette.shouldStilt(bake.paletteIndex(index))) {
                continue;
            }
            candidates = true;
            if (trunk && !IrisObjectShaping.isTrunk(palette.stiltDefault(bake.paletteIndex(index)))) {
                continue;
            }
            int cellX = context.x + bake.offsetX(index);
            int cellZ = context.z + bake.offsetZ(index);
            int startY = targetLayer + state.y;
            if (!rock && state.placer.caveCell(cellX, startY, cellZ) == IObjectPlacer.CaveCell.GROUND) {
                buried = true;
                continue;
            }
            exposed = true;
            int gap = caveGap(state.placer, cellX, startY, cellZ, up, reach, underwater);
            if (gap != NO_GROUND && (closest == NO_GROUND || gap < closest)) {
                closest = gap;
            }
        }
        if (buried && !exposed) {
            return;
        }
        if (!candidates) {
            return;
        }
        if (closest == NO_GROUND) {
            state.caveUnseated = true;
            return;
        }
        state.y += up ? closest : -closest;
    }

    private static int caveGap(IObjectPlacer placer, int x, int startY, int z, boolean up, int reach, boolean underwater) {
        if (placer.caveCell(x, startY, z) == IObjectPlacer.CaveCell.GROUND) {
            return 0;
        }
        int direction = up ? 1 : -1;
        for (int step = 1; step <= reach; step++) {
            IObjectPlacer.CaveCell cell = placer.caveCell(x, startY + direction * step, z);
            if (cell == IObjectPlacer.CaveCell.GROUND) {
                return step - 1;
            }
            if (cell == IObjectPlacer.CaveCell.FLUID && !underwater) {
                return NO_GROUND;
            }
        }
        return NO_GROUND;
    }

    static NativeBlockState dominantRock(ObjectPlacementBake bake, PlacementPalette palette, int targetLayer) {
        Map<NativeBlockState, Integer> counts = new LinkedHashMap<>();
        for (int index = 0; index < bake.count(); index++) {
            int entry = bake.paletteIndex(index);
            if (bake.layerY(index) == targetLayer && palette.shouldStilt(entry)) {
                NativeBlockState state = palette.stiltDefault(entry);
                if (IrisObjectShaping.isStiltFiller(state)) {
                    counts.merge(state, 1, Integer::sum);
                }
            }
        }
        NativeBlockState best = null;
        int bestCount = 0;
        for (Map.Entry<NativeBlockState, Integer> count : counts.entrySet()) {
            if (count.getValue() > bestCount) {
                best = count.getKey();
                bestCount = count.getValue();
            }
        }
        return best;
    }

    private void fill(PlacementContext context, PlacementState state, Void ignored) {
        if (state.caveUnseated) {
            state.reject("cave-no-ground");
            return;
        }
        if (state.grounding != null) {
            return;
        }
        StiltLayers layers = stiltLayers(state.bake, state.palette);
        if (layers.isEmpty()) {
            return;
        }
        new StiltFill(context, state, mode, layers.lowest(), layers.highest()).run();
    }
}
