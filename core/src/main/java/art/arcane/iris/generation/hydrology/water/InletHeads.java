package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.InletSites.Anchor;

import java.util.List;

/**
 * Where a traced sea inlet has to start: past ground too high or too steep beside it, inside its own territory, and
 * not running along the sea.
 */
final class InletHeads {
    private static final float MOUTH_ZONE = 32f;
    private static final float BESIDE_SEA_MARGIN = 10f;
    private static final float BESIDE_SEA_SHARE = 0.4f;
    private static final float SCAN_STEP = 8f;
    private static final float BESIDE_NEAR = 1f;
    private static final float FAR_BANK_SHARE = 1.5f;
    private static final float HEAD_LOOK_BACK = 16f;
    private static final int PROFILE_STEP = 4;
    private static final float CLIFF_RISE = 14f;

    private final HydrologySettings settings;
    private final HydrologySettings.SeaInlets config;
    private final HeightLattice fine;
    private final float gradedHeight;
    private final InletSites sites;
    private final InletProfile profile;

    InletHeads(HydrologySettings settings, HeightLattice fine, float gradedHeight, InletSites sites, InletProfile profile) {
        this.settings = settings;
        this.config = settings.underground().seaInlets();
        this.fine = fine;
        this.gradedHeight = gradedHeight;
        this.sites = sites;
        this.profile = profile;
    }

    float farBankLimit() {
        return settings.seaLevel() + FAR_BANK_SHARE * gradedHeight;
    }

    int territoryHead(float[] xs, float[] zs, long shape, Anchor anchor, List<Anchor> rivals) {
        float[] distance = ReachShaper.distances(xs, zs);
        for (int point = xs.length - 1; point >= 0; point--) {
            if (!sites.inTerritory(anchor, rivals, xs[point], zs[point])) {
                float keep = distance[point] + SCAN_STEP;
                int head = point;
                while (head < xs.length - 1 && distance[head] < keep) {
                    head++;
                }
                return head;
            }
        }
        return 0;
    }

    int groundedHead(float[] xs, float[] zs, long id, long shape) {
        float[] distance = ReachShaper.distances(xs, zs);
        float total = distance[distance.length - 1];
        float[] widths = profile.widths(shape, distance);
        int band = config.bankBand();
        float limit = settings.seaLevel() + gradedHeight;
        float farLimit = settings.seaLevel() + FAR_BANK_SHARE * gradedHeight;
        int rings = band / PROFILE_STEP + 1;
        int[] columnX = new int[2 * rings + 1];
        int[] columnZ = new int[2 * rings + 1];
        HydrologySampleBuffer samples = new HydrologySampleBuffer(columnX.length);
        int stops = (int) Math.ceil(total / SCAN_STEP);
        int point = xs.length - 1;
        for (int stop = 0; stop <= stops; stop++) {
            float wanted = total - stop * SCAN_STEP;
            while (point > 0 && distance[point] > wanted) {
                point--;
            }
            int before = Math.max(0, point - 1);
            int after = Math.min(xs.length - 1, point + 1);
            double length = Math.max(1e-3D, Math.hypot(xs[after] - xs[before], zs[after] - zs[before]));
            double nx = -(zs[after] - zs[before]) / length;
            double nz = (xs[after] - xs[before]) / length;
            for (int ring = 0; ring < rings; ring++) {
                double out = widths[point] + BESIDE_NEAR + ring * PROFILE_STEP;
                columnX[2 * ring] = (int) Math.floor(xs[point] + out * nx);
                columnZ[2 * ring] = (int) Math.floor(zs[point] + out * nz);
                columnX[2 * ring + 1] = (int) Math.floor(xs[point] - out * nx);
                columnZ[2 * ring + 1] = (int) Math.floor(zs[point] - out * nz);
            }
            columnX[2 * rings] = (int) Math.floor(xs[point]);
            columnZ[2 * rings] = (int) Math.floor(zs[point]);
            fine.sampleColumns(columnX, columnZ, samples);
            boolean inland = total - distance[point] > MOUTH_ZONE;
            boolean bad = !samples.ocean()[2 * rings] && samples.height()[2 * rings] > limit;
            for (int ring = 0; ring < rings && !bad; ring++) {
                for (int side = 0; side < 2 && !bad; side++) {
                    int index = 2 * ring + side;
                    if (samples.ocean()[index]) {
                        continue;
                    }
                    float height = samples.height()[index];
                    bad = height > (ring >= rings / 2 ? farLimit : limit) || inland && ring < 2 && height < settings.seaLevel();
                    if (!bad && ring > 0 && !samples.ocean()[index - 2]) {
                        bad = height - samples.height()[index - 2] >= CLIFF_RISE;
                    }
                }
            }
            if (bad) {
                float keep = distance[point] + band + widths[point];
                int head = point;
                while (head < xs.length - 1 && distance[head] < keep) {
                    head++;
                }
                return total - distance[head] >= config.length().min() ? head : -1;
            }
        }
        return headFacesHighGround(xs, zs, widths, distance, limit) ? headBack(distance, total) : 0;
    }

    private boolean headFacesHighGround(float[] xs, float[] zs, float[] widths, float[] distance, float limit) {
        int ahead = 0;
        while (ahead < xs.length - 1 && distance[ahead] < SCAN_STEP) {
            ahead++;
        }
        double length = Math.max(1e-3D, Math.hypot(xs[0] - xs[ahead], zs[0] - zs[ahead]));
        double tx = (xs[0] - xs[ahead]) / length;
        double tz = (zs[0] - zs[ahead]) / length;
        int rays = 7;
        int rings = config.bankBand() / PROFILE_STEP;
        int[] columnX = new int[rays * rings];
        int[] columnZ = new int[rays * rings];
        for (int ray = 0; ray < rays; ray++) {
            double angle = Math.toRadians(-90D + 30D * ray);
            double dx = tx * Math.cos(angle) - tz * Math.sin(angle);
            double dz = tx * Math.sin(angle) + tz * Math.cos(angle);
            for (int ring = 0; ring < rings; ring++) {
                float out = widths[0] + (ring + 1) * PROFILE_STEP;
                columnX[ray * rings + ring] = (int) Math.floor(xs[0] + out * dx);
                columnZ[ray * rings + ring] = (int) Math.floor(zs[0] + out * dz);
            }
        }
        HydrologySampleBuffer samples = new HydrologySampleBuffer(columnX.length);
        fine.sampleColumns(columnX, columnZ, samples);
        for (int index = 0; index < columnX.length; index++) {
            if (samples.ocean()[index]) {
                continue;
            }
            if (samples.height()[index] > limit || index % rings > 0 && !samples.ocean()[index - 1] && samples.height()[index] - samples.height()[index - 1] >= CLIFF_RISE) {
                return true;
            }
        }
        return false;
    }

    private int headBack(float[] distance, float total) {
        int head = 0;
        while (head < distance.length - 1 && distance[head] < HEAD_LOOK_BACK) {
            head++;
        }
        return total - distance[head] >= config.length().min() ? head : -1;
    }

    boolean besideSea(Reach reach) {
        float[] distance = ReachShaper.distances(reach.xs(), reach.zs());
        float total = distance[distance.length - 1];
        int stops = 0;
        int beside = 0;
        int point = 0;
        int directions = 8;
        int[] columnX = new int[directions];
        int[] columnZ = new int[directions];
        HydrologySampleBuffer samples = new HydrologySampleBuffer(directions);
        for (float s = 0f; s <= total; s += SCAN_STEP) {
            while (point < distance.length - 1 && distance[point] < s) {
                point++;
            }
            float radius = reach.halfWidth()[point] + BESIDE_SEA_MARGIN;
            for (int direction = 0; direction < directions; direction++) {
                double angle = 2D * Math.PI * direction / directions;
                columnX[direction] = (int) Math.floor(reach.xs()[point] + radius * Math.cos(angle));
                columnZ[direction] = (int) Math.floor(reach.zs()[point] + radius * Math.sin(angle));
            }
            fine.sampleColumns(columnX, columnZ, samples);
            boolean sea = false;
            for (int direction = 0; direction < directions; direction++) {
                sea |= samples.ocean()[direction];
            }
            stops++;
            beside += sea ? 1 : 0;
        }
        return beside > BESIDE_SEA_SHARE * stops;
    }
}
