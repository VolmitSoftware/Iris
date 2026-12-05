package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.CoastalLand;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;
import art.arcane.iris.generation.hydrology.underground.GrottoSites.Anchor;
import art.arcane.iris.generation.hydrology.water.TidalPlanner;

import java.util.ArrayList;
import java.util.List;

import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.CAVERN_WIDTH_MIN;
import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.CLEAR_BAND;
import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.CLEAR_MARGIN;
import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.RAYS;
import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.ROOF_KEEP;
import static art.arcane.iris.generation.hydrology.underground.GrottoPlanner.STEP;

/**
 * Walks a grotto's course from a rocky coast cell: out to sea, then inland under cover, meandering and turning aside
 * from blocked ground, rival territory, open ground and its own earlier path.
 */
final class GrottoWalker {
    private static final int CELL = WindowPlanner.CELL;
    private static final float OFFSHORE = 18f;
    private static final float OPEN_RUN = 56f;
    private static final float WALK_CLEAR = 9f;
    private static final float MIN_COVERED = 32f;
    private static final float COVERED_SHARE = 0.45f;
    private static final float MEANDER_MIN = 48f;
    private static final float MEANDER_SPAN = 36f;
    private static final float MEANDER_RAMP = 22f;
    private static final float SELF_APART = 16f;
    private static final int SELF_SKIP = 10;
    private static final double MEANDER_ANGLE = Math.toRadians(74D);
    private static final double SECOND_ANGLE = Math.toRadians(24D);
    private static final double SECOND_WAVE = 0.43D;
    private static final double MAX_TURN = Math.toRadians(17D);
    private static final double OPTION_TURN = Math.toRadians(26D);
    private static final int OPTION_PAIRS = 4;
    private static final double RISE_WEIGHT = 0.6D;
    private static final float WALK_SHRINK = 1.15f;
    private static final float ARM_RING = 12f;
    private static final long SALT_ID = 0x4752544944L;
    private static final long SALT_SITE = 0x4752545354L;
    private static final long SALT_LENGTH = 0x4752544C4EL;
    private static final long SALT_MEANDER = 0x4752544D52L;

    private final HydrologySettings.Grottos config;
    private final HeightLattice fine;
    private final TidalPlanner tidal;
    private final GrottoSites sites;
    private final long seed;
    private final int sea;

    GrottoWalker(HydrologySettings settings, HeightLattice fine, TidalPlanner tidal, GrottoSites sites) {
        this.config = settings.underground().grottos();
        this.fine = fine;
        this.tidal = tidal;
        this.sites = sites;
        this.seed = settings.seed();
        this.sea = settings.seaLevel();
    }

    Walk walk(WindowKey window, GrottoView view, Anchor anchor, List<Anchor> rivals, int start) {
        DemGrid grid = view.grid();
        int side = view.land().oceanSide(start);
        float startX = grid.blockX(start);
        float startZ = grid.blockZ(start);
        double seaward = Math.atan2(CoastalLand.stepJ(side), CoastalLand.stepI(side));
        float x = startX + CoastalLand.stepI(side) * CELL;
        float z = startZ + CoastalLand.stepJ(side) * CELL;
        if (!isOcean(x, z)) {
            return null;
        }
        for (float out = 0f; out < OFFSHORE; out += STEP) {
            float nx = x + (float) Math.cos(seaward) * STEP;
            float nz = z + (float) Math.sin(seaward) * STEP;
            if (!isOcean(nx, nz)) {
                break;
            }
            x = nx;
            z = nz;
        }
        int hashX = (int) startX;
        int hashZ = (int) startZ;
        float target = WALK_SHRINK * (config.length().min() + (config.length().max() - config.length().min()) * (float) CellHash.unit(CellHash.mix(seed, SALT_LENGTH, hashX, hashZ)));
        double wave = MEANDER_MIN + MEANDER_SPAN * CellHash.unit(CellHash.mix(seed, SALT_MEANDER, hashX, hashZ));
        double phase = 2D * Math.PI * CellHash.unit(CellHash.mix(seed, SALT_MEANDER + 1L, hashX, hashZ));
        double phaseSecond = 2D * Math.PI * CellHash.unit(CellHash.mix(seed, SALT_MEANDER + 2L, hashX, hashZ));
        List<float[]> stations = new ArrayList<>();
        stations.add(new float[]{x, z});
        double heading = seaward + Math.PI;
        float walked = 0f;
        float landed = -1f;
        float covered = -1f;
        int coast = -1;
        int coveredFrom = -1;
        while (walked < target + OFFSHORE) {
            double base = landed < 0f ? seaward + Math.PI : baseHeading(view, x, z, heading);
            float past = landed < 0f ? 0f : walked - landed;
            double ramp = Math.min(1D, past / MEANDER_RAMP);
            double meander = ramp * (MEANDER_ANGLE * StrictMath.sin(2D * Math.PI * past / wave + phase)
                    + SECOND_ANGLE * StrictMath.sin(2D * Math.PI * past / (wave * SECOND_WAVE) + phaseSecond));
            double wanted = base + meander;
            double turn = Math.clamp(normal(wanted - heading), -MAX_TURN, MAX_TURN);
            double sign = meander >= 0D ? 1D : -1D;
            boolean moved = false;
            for (int option = 0; option <= 2 * OPTION_PAIRS && !moved; option++) {
                double offset = option == 0 ? 0D : (option % 2 == 1 ? sign : -sign) * OPTION_TURN * ((option + 1) / 2);
                double next = heading + turn + offset;
                float nx = x + (float) Math.cos(next) * STEP;
                float nz = z + (float) Math.sin(next) * STEP;
                Check check = check(window, view, anchor, rivals, stations, nx, nz, landed >= 0f, covered >= 0f, walked + STEP - landed);
                if (check == Check.REFUSED) {
                    continue;
                }
                heading = next;
                x = nx;
                z = nz;
                walked += STEP;
                stations.add(new float[]{x, z});
                if (landed < 0f && check != Check.SEA) {
                    landed = walked;
                    coast = stations.size() - 1;
                }
                if (covered < 0f && check == Check.COVERED) {
                    covered = walked;
                    coveredFrom = stations.size() - 1;
                }
                moved = true;
            }
            if (!moved) {
                break;
            }
        }
        float length = walked - landed;
        float coveredLength = walked - covered;
        if (coast < 0 || covered < 0f) {
            return null;
        }
        if (length < config.length().min() || coveredLength < Math.max(MIN_COVERED, COVERED_SHARE * length)) {
            return null;
        }
        float[] xs = new float[stations.size()];
        float[] zs = new float[stations.size()];
        for (int index = 0; index < xs.length; index++) {
            xs[index] = stations.get(index)[0];
            zs[index] = stations.get(index)[1];
        }
        return new Walk(xs, zs, coast, coveredFrom, CellHash.mix(CellHash.mix(seed, SALT_ID, hashX, hashZ), SALT_SITE, (int) xs[0], (int) zs[0]));
    }

    private static double normal(double angle) {
        return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    private double baseHeading(GrottoView view, float x, float z, double fallback) {
        DemGrid grid = view.grid();
        int i = Math.floorDiv((int) Math.floor(x) - grid.originX(), CELL);
        int j = Math.floorDiv((int) Math.floor(z) - grid.originZ(), CELL);
        if (i < 2 || j < 2 || i >= grid.width() - 2 || j >= grid.depth() - 2) {
            return fallback;
        }
        float[] coast = view.coast();
        float[] height = view.samples().height();
        double coastX = coast[grid.index(i + 2, j)] - coast[grid.index(i - 2, j)];
        double coastZ = coast[grid.index(i, j + 2)] - coast[grid.index(i, j - 2)];
        double coastLength = Math.hypot(coastX, coastZ);
        double riseX = height[grid.index(i + 2, j)] - height[grid.index(i - 2, j)];
        double riseZ = height[grid.index(i, j + 2)] - height[grid.index(i, j - 2)];
        double riseLength = Math.hypot(riseX, riseZ);
        double dirX = coastLength > 0D ? coastX / coastLength : 0D;
        double dirZ = coastLength > 0D ? coastZ / coastLength : 0D;
        if (riseLength > 0D) {
            dirX += RISE_WEIGHT * riseX / riseLength;
            dirZ += RISE_WEIGHT * riseZ / riseLength;
        }
        return dirX == 0D && dirZ == 0D ? fallback : Math.atan2(dirZ, dirX);
    }

    private Check check(WindowKey window, GrottoView view, Anchor anchor, List<Anchor> rivals, List<float[]> stations, float x, float z, boolean landed, boolean covered, float sinceLand) {
        DemGrid grid = view.grid();
        int i = Math.floorDiv((int) Math.floor(x) - grid.originX(), CELL);
        int j = Math.floorDiv((int) Math.floor(z) - grid.originZ(), CELL);
        if (i < 2 || j < 2 || i >= grid.width() - 2 || j >= grid.depth() - 2 || view.blocked()[grid.index(i, j)]) {
            return Check.REFUSED;
        }
        if (!sites.inTerritory(anchor, rivals, x, z) || foreignArmNear(window, x, z)) {
            return Check.REFUSED;
        }
        for (int index = 0; index < stations.size() - SELF_SKIP; index++) {
            float[] station = stations.get(index);
            float dx = station[0] - x;
            float dz = station[1] - z;
            if (dx * dx + dz * dz < SELF_APART * SELF_APART) {
                return Check.REFUSED;
            }
        }
        int[] columnX = new int[RAYS + 1];
        int[] columnZ = new int[RAYS + 1];
        for (int ray = 0; ray < RAYS; ray++) {
            double angle = 2D * Math.PI * ray / RAYS;
            columnX[ray] = (int) Math.floor(x + WALK_CLEAR * Math.cos(angle));
            columnZ[ray] = (int) Math.floor(z + WALK_CLEAR * Math.sin(angle));
        }
        columnX[RAYS] = (int) Math.floor(x);
        columnZ[RAYS] = (int) Math.floor(z);
        HydrologySampleBuffer samples = new HydrologySampleBuffer(RAYS + 1);
        fine.sampleColumns(columnX, columnZ, samples);
        boolean ocean = samples.ocean()[RAYS];
        if (!landed && ocean) {
            return Check.SEA;
        }
        if (landed && ocean || (samples.permission()[RAYS] & HydrologySampleBuffer.ALLOW_STREAMS) == 0 && !ocean) {
            return Check.REFUSED;
        }
        float lowest = samples.height()[RAYS];
        boolean oceanNear = false;
        for (int ray = 0; ray < RAYS; ray++) {
            oceanNear |= samples.ocean()[ray];
            lowest = Math.min(lowest, samples.height()[ray]);
        }
        float needed = sea + config.headroom().min() + ROOF_KEEP;
        boolean roofed = !oceanNear && lowest >= needed;
        if (covered) {
            return roofed ? Check.COVERED : Check.REFUSED;
        }
        if (roofed) {
            return Check.COVERED;
        }
        return sinceLand > OPEN_RUN ? Check.REFUSED : Check.OPEN;
    }

    private boolean foreignArmNear(WindowKey window, float x, float z) {
        float clearance = CLEAR_BAND + CLEAR_MARGIN + config.radius().max() + CAVERN_WIDTH_MIN;
        if (!tidal.foreignArmMayReach(window, x, z, clearance)) {
            return false;
        }
        int rings = (int) Math.ceil(clearance / ARM_RING);
        int[] columnX = new int[RAYS * rings + 1];
        int[] columnZ = new int[RAYS * rings + 1];
        for (int ray = 0; ray < RAYS; ray++) {
            double angle = 2D * Math.PI * ray / RAYS;
            for (int ring = 0; ring < rings; ring++) {
                float out = (ring + 1) * ARM_RING;
                columnX[ray * rings + ring] = (int) Math.floor(x + out * Math.cos(angle));
                columnZ[ray * rings + ring] = (int) Math.floor(z + out * Math.sin(angle));
            }
        }
        columnX[RAYS * rings] = (int) Math.floor(x);
        columnZ[RAYS * rings] = (int) Math.floor(z);
        HydrologySampleBuffer samples = new HydrologySampleBuffer(columnX.length);
        fine.sampleColumns(columnX, columnZ, samples);
        float limit = tidal.armGroundLimit();
        for (int index = 0; index < columnX.length; index++) {
            if (!samples.ocean()[index] && samples.height()[index] <= limit) {
                return true;
            }
        }
        return false;
    }

    private boolean isOcean(float x, float z) {
        int[] columnX = {(int) Math.floor(x)};
        int[] columnZ = {(int) Math.floor(z)};
        HydrologySampleBuffer samples = new HydrologySampleBuffer(1);
        fine.sampleColumns(columnX, columnZ, samples);
        return samples.ocean()[0] && samples.height()[0] < sea;
    }

    private enum Check {
        SEA,
        OPEN,
        COVERED,
        REFUSED
    }

    record Walk(float[] xs, float[] zs, int coast, int coveredFrom, long id) {
    }
}
