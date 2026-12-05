package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;

/** Keeps sea inlets clear of rivers, ponds and high banked ground: the cells they may not trace through and the head they cut back to. */
final class InletClearance {
    private static final int CELL = WindowPlanner.CELL;
    private static final float CLEARANCE_MARGIN = 4f;
    private static final int CLEARANCE_BAND = 24;
    private static final int LOW_RIVER = 2;
    private static final float LOW_RIVER_BAND = 4f;
    private static final float WALK_WIDTH = 4f;
    private static final float BANK_FIELD_SHARE = 0.125f;

    private final HydrologySettings settings;
    private final HydrologySettings.SeaInlets config;
    private final float gradedHeight;
    private final InletProfile profile;

    InletClearance(HydrologySettings settings, float gradedHeight, InletProfile profile) {
        this.settings = settings;
        this.config = settings.underground().seaInlets();
        this.gradedHeight = gradedHeight;
        this.profile = profile;
    }

    boolean[] wet(DemGrid grid, ShapedNetwork network) {
        boolean[] wet = new boolean[grid.values().length];
        for (Reach river : network.reaches()) {
            float band = Math.min(river.tier().bankBand(), CLEARANCE_BAND) + CLEARANCE_MARGIN + WALK_WIDTH;
            for (int point = 0; point < river.xs().length; point += 2) {
                float apart = river.grade()[point] - settings.seaLevel() <= LOW_RIVER ? CLEARANCE_MARGIN + LOW_RIVER_BAND : band;
                grid.markDisc(wet, river.xs()[point], river.zs()[point], river.halfWidth()[point] + apart);
            }
        }
        for (Pond pond : network.ponds()) {
            PondMask mask = pond.mask();
            float radius = 1.5f * mask.step() + Math.max(settings.ponds().shore().taper(), CLEARANCE_BAND) + CLEARANCE_MARGIN;
            mask.markOn(grid, wet, radius);
        }
        return wet;
    }

    void banked(DemGrid grid, HydrologySampleBuffer samples, boolean[] wet) {
        int radius = (int) Math.ceil(BANK_FIELD_SHARE * config.bankBand() / CELL);
        int width = grid.width();
        int depth = grid.depth();
        float limit = settings.seaLevel() + gradedHeight;
        boolean[] high = new boolean[width * depth];
        for (int cell = 0; cell < high.length; cell++) {
            high[cell] = !samples.ocean()[cell] && samples.height()[cell] > limit;
        }
        boolean[] across = new boolean[high.length];
        for (int j = 0; j < depth; j++) {
            int last = Integer.MIN_VALUE / 2;
            for (int i = 0; i < width; i++) {
                last = high[j * width + i] ? i : last;
                across[j * width + i] = i - last <= radius;
            }
            last = Integer.MAX_VALUE / 2;
            for (int i = width - 1; i >= 0; i--) {
                last = high[j * width + i] ? i : last;
                across[j * width + i] |= last - i <= radius;
            }
        }
        for (int i = 0; i < width; i++) {
            int last = Integer.MIN_VALUE / 2;
            for (int j = 0; j < depth; j++) {
                last = across[j * width + i] ? j : last;
                wet[j * width + i] |= j - last <= radius;
            }
            last = Integer.MAX_VALUE / 2;
            for (int j = depth - 1; j >= 0; j--) {
                last = across[j * width + i] ? j : last;
                wet[j * width + i] |= last - j <= radius;
            }
        }
    }

    int clearHead(float[] xs, float[] zs, long shape, ShapedNetwork network) {
        float[] distance = ReachShaper.distances(xs, zs);
        float[] widths = profile.widths(shape, distance);
        float keep = 0f;
        for (Reach river : network.reaches()) {
            float band = Math.min(river.tier().bankBand(), CLEARANCE_BAND) + CLEARANCE_MARGIN;
            for (int segment = 0; segment < river.xs().length; segment++) {
                float apart = river.grade()[segment] - settings.seaLevel() <= LOW_RIVER ? CLEARANCE_MARGIN + LOW_RIVER_BAND : band;
                keep = Math.max(keep, blocked(xs, zs, widths, distance, river.xs()[segment], river.zs()[segment], river.halfWidth()[segment] + apart));
            }
        }
        for (Pond pond : network.ponds()) {
            PondMask mask = pond.mask();
            float radius = 1.5f * mask.step() + Math.max(settings.ponds().shore().taper(), CLEARANCE_BAND) + CLEARANCE_MARGIN;
            for (int j = 0; j < mask.depth(); j++) {
                for (int i = 0; i < mask.width(); i++) {
                    if (mask.node(i, j)) {
                        keep = Math.max(keep, blocked(xs, zs, widths, distance, mask.originX() + i * mask.step(), mask.originZ() + j * mask.step(), radius));
                    }
                }
            }
        }
        if (keep <= 0f) {
            return 0;
        }
        int head = 0;
        while (head < distance.length - 1 && distance[head] < keep) {
            head++;
        }
        return head;
    }

    private static float blocked(float[] xs, float[] zs, float[] widths, float[] distance, float x, float z, float radius) {
        for (int point = xs.length - 1; point >= 0; point--) {
            float gap = widths[point] + radius;
            float dx = xs[point] - x;
            float dz = zs[point] - z;
            if (dx * dx + dz * dz < gap * gap) {
                return distance[point] + radius + widths[point];
            }
        }
        return 0f;
    }
}
