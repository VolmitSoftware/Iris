package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.volmlib.util.noise.SimplexNoise;

import java.util.List;

import static art.arcane.iris.generation.hydrology.water.PondBox.AXIS_X;
import static art.arcane.iris.generation.hydrology.water.PondBox.AXIS_Z;

/**
 * Samples pond boxes and floods them: the shore noise lifts ground near the waterline so shorelines wander, and walls
 * between samples hold water back where the noisy ground rises above it.
 */
final class PondFlooder {
    private static final double SHORE_WAVELENGTH = 16D;
    private static final double SIMPLEX_FEATURE_SIZE = 100D;
    private static final long SALT_SHORE = 0x53484f52454e5aL;

    private final HydrologySettings settings;
    private final SimplexNoise shore;

    PondFlooder(HydrologySettings settings) {
        this.settings = settings;
        this.shore = new SimplexNoise(CellHash.mix(settings.seed(), SALT_SHORE, 0, 0));
    }

    /** Samples the box over {@code area}, clipped to the coarse grid. */
    PondBox box(DemGrid raw, HeightLattice fine, Area area, CupSet cups, int stride) {
        int lastX = raw.originX() + (raw.width() - 1) * raw.cell();
        int lastZ = raw.originZ() + (raw.depth() - 1) * raw.cell();
        return box(fine, new Area(Math.max(area.minX(), raw.originX()), Math.max(area.minZ(), raw.originZ()), Math.min(area.maxX(), lastX),
                Math.min(area.maxZ(), lastZ)), cups, stride, null);
    }

    PondBox box(HeightLattice fine, Area area, CupSet cups, int stride, LakeCandidate bound) {
        int step = fine.cell() * stride;
        int originX = Math.ceilDiv(area.minX(), step) * step;
        int originZ = Math.ceilDiv(area.minZ(), step) * step;
        int lastX = Math.floorDiv(area.maxX(), step) * step;
        int lastZ = Math.floorDiv(area.maxZ(), step) * step;
        int width = (lastX - originX) / step + 1;
        int depth = (lastZ - originZ) / step + 1;
        if (width < 3 || depth < 3) {
            return null;
        }
        HydrologySampleBuffer samples = new HydrologySampleBuffer(width * depth);
        fine.fill(originX / fine.cell(), originZ / fine.cell(), width, depth, stride, samples);
        List<CupSet.Cup> near = cups.within(originX, originZ, lastX, lastZ);
        float[] ground = samples.height();
        boolean[] ocean = samples.ocean();
        float[] lift = new float[ground.length];
        boolean[] inside = bound == null ? null : new boolean[ground.length];
        boolean rounded = settings.ponds().shore().roundness() > 0f;
        for (int node = 0; node < ground.length; node++) {
            int x = originX + (node % width) * step;
            int z = originZ + (node / width) * step;
            for (CupSet.Cup cup : near) {
                ground[node] = Math.min(ground[node], cup.floorAt(x, z));
            }
            lift[node] = rounded ? shoreLift(x, z) : 0f;
            if (inside != null) {
                inside[node] = bound.bounds(x, z);
            }
        }
        return new PondBox(originX, originZ, width, depth, step, ground, lift, ocean, inside);
    }

    private float shoreLift(int x, int z) {
        double scale = SIMPLEX_FEATURE_SIZE / SHORE_WAVELENGTH;
        double signed = shore.noiseSigned(x * scale, z * scale);
        return (float) (settings.ponds().shore().roundness() * 0.5D * (1D + Math.clamp(signed, -1D, 1D)));
    }

    /** The nodes {@code level} water floods from {@code floor}, or null when it is not under water or reaches the box edge. */
    boolean[] flood(PondBox box, float[] ground, int floor, int level) {
        if (!(ground[floor] - box.lift()[floor] < level) || box.escapes(floor)) {
            return null;
        }
        return spread(box, ground, floor, level, null);
    }

    /** The nodes {@code level} water floods from {@code floor} without leaving {@code inside}. */
    boolean[] floodWithin(PondBox box, float[] ground, boolean[] inside, int floor, int level) {
        return spread(box, ground, floor, level, inside);
    }

    /** Spreads water from {@code floor}; without bounds the flood fails (null) once it reaches the box edge. */
    private boolean[] spread(PondBox box, float[] ground, int floor, int level, boolean[] inside) {
        float[] lift = box.lift();
        boolean[] wet = new boolean[ground.length];
        int[] queue = new int[ground.length];
        int head = 0;
        int tail = 0;
        wet[floor] = true;
        queue[tail++] = floor;
        while (head < tail) {
            int node = queue[head++];
            for (int axis = 0; axis < AXIS_X.length; axis++) {
                int neighbour = box.across(node, axis);
                if (neighbour < 0 || wet[neighbour] || inside != null && !inside[neighbour] || !(ground[neighbour] - lift[neighbour] < level)
                        || wall(box, ground, node, neighbour, axis, level)) {
                    continue;
                }
                if (inside == null && box.escapes(neighbour)) {
                    return null;
                }
                wet[neighbour] = true;
                queue[tail++] = neighbour;
            }
        }
        return wet;
    }

    private boolean wall(PondBox box, float[] ground, int from, int to, int axis, int level) {
        if (ground[from] < level && ground[to] < level) {
            return false;
        }
        int step = box.step();
        int x = box.x(from);
        int z = box.z(from);
        for (int offset = 1; offset < step; offset++) {
            float between = ground[from] + (ground[to] - ground[from]) * offset / step;
            if (between - shoreLift(x + AXIS_X[axis] * offset, z + AXIS_Z[axis] * offset) >= level) {
                return true;
            }
        }
        return false;
    }

    float[] dam(PondBox box, float[] ground, int floor, float spill) {
        boolean[] inside = new boolean[ground.length];
        int[] queue = new int[ground.length];
        int[] around = new int[8];
        int head = 0;
        int tail = 0;
        inside[floor] = true;
        queue[tail++] = floor;
        while (head < tail) {
            int neighbours = box.around(queue[head++], around);
            for (int index = 0; index < neighbours; index++) {
                int neighbour = around[index];
                if (!inside[neighbour] && ground[neighbour] < spill) {
                    inside[neighbour] = true;
                    queue[tail++] = neighbour;
                }
            }
        }
        float crest = spill + settings.ponds().dams().maxRaise();
        float[] raised = ground.clone();
        for (int member = 0; member < tail; member++) {
            int neighbours = box.around(queue[member], around);
            for (int index = 0; index < neighbours; index++) {
                if (!inside[around[index]]) {
                    raised[around[index]] = Math.max(raised[around[index]], crest);
                }
            }
        }
        return raised;
    }

    /** Block bounds of a pond box, both ends inclusive. */
    record Area(int minX, int minZ, int maxX, int maxZ) {
    }
}
