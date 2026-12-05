package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.CoastalLand;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.SiteLattice;
import art.arcane.iris.generation.hydrology.grid.SiteMemo;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;

import java.util.ArrayList;
import java.util.List;

/**
 * The grotto sites: one anchor per lattice site on the rockiest coast near its hashed target, thinned where anchors
 * crowd, and the territory each holds against its rivals.
 */
final class GrottoSites {
    private static final int CELL = WindowPlanner.CELL;
    private static final int MEMO_SITES = 4096;
    static final int ROCK_MARGIN = 6;
    static final float MIN_ROCK = 18f;
    private static final float CROWD_SHARE = 2f;
    private static final long SALT_RANK = 0x4752545241L;
    private static final long SALT_DENSITY = 0x4752544454L;
    private static final long SALT_TARGET_X = 0x4752545458L;
    private static final long SALT_TARGET_Z = 0x475254545AL;

    private final HydrologySettings settings;
    private final HydrologySettings.Grottos config;
    private final HeightLattice fine;
    private final int stride;
    private final long seed;
    private final int sea;
    private final float territory;
    private final SiteMemo<Anchor> anchors = new SiteMemo<>(MEMO_SITES, this::locate);

    GrottoSites(HydrologySettings settings, HeightLattice fine, float territory) {
        this.settings = settings;
        this.config = settings.underground().grottos();
        this.fine = fine;
        this.stride = CELL / fine.cell();
        this.seed = settings.seed();
        this.sea = settings.seaLevel();
        this.territory = territory;
    }

    List<Anchor> own(WindowKey window) {
        int spacing = config.spacing();
        int minSiteX = Math.floorDiv(window.wx() * WindowKey.SIZE, spacing) - 1;
        int maxSiteX = Math.floorDiv((window.wx() + 1) * WindowKey.SIZE - 1, spacing) + 1;
        int minSiteZ = Math.floorDiv(window.wz() * WindowKey.SIZE, spacing) - 1;
        int maxSiteZ = Math.floorDiv((window.wz() + 1) * WindowKey.SIZE - 1, spacing) + 1;
        List<Anchor> own = new ArrayList<>();
        for (int siteZ = minSiteZ; siteZ <= maxSiteZ; siteZ++) {
            for (int siteX = minSiteX; siteX <= maxSiteX; siteX++) {
                Anchor anchor = anchors.at(siteX, siteZ);
                if (anchor.active() && anchor.owner().equals(window) && !crowded(anchor)) {
                    own.add(anchor);
                }
            }
        }
        return own;
    }

    private boolean crowded(Anchor anchor) {
        int spacing = config.spacing();
        double apart = CROWD_SHARE * territory;
        int minSiteX = Math.floorDiv((int) Math.floor(anchor.x() - apart), spacing) - 1;
        int maxSiteX = Math.floorDiv((int) Math.ceil(anchor.x() + apart), spacing) + 1;
        int minSiteZ = Math.floorDiv((int) Math.floor(anchor.z() - apart), spacing) - 1;
        int maxSiteZ = Math.floorDiv((int) Math.ceil(anchor.z() + apart), spacing) + 1;
        long rank = rank(anchor);
        for (int siteZ = minSiteZ; siteZ <= maxSiteZ; siteZ++) {
            for (int siteX = minSiteX; siteX <= maxSiteX; siteX++) {
                Anchor other = anchors.at(siteX, siteZ);
                if (other.active() && (other.siteX() != anchor.siteX() || other.siteZ() != anchor.siteZ())
                        && Math.hypot(other.x() - anchor.x(), other.z() - anchor.z()) < apart && rank(other) > rank) {
                    return true;
                }
            }
        }
        return false;
    }

    private long rank(Anchor anchor) {
        return CellHash.mix(seed, SALT_RANK, anchor.siteX(), anchor.siteZ());
    }

    private Anchor locate(int siteX, int siteZ) {
        int spacing = config.spacing();
        SiteLattice.Target target = SiteLattice.target(seed, SALT_TARGET_X, SALT_TARGET_Z, siteX, siteZ, spacing);
        double targetX = target.x();
        double targetZ = target.z();
        if (SiteLattice.thinnedOut(seed, SALT_DENSITY, siteX, siteZ, settings.density())) {
            return new Anchor(siteX, siteZ, WindowKey.containing((int) Math.floor(targetX), (int) Math.floor(targetZ)), targetX, targetZ, false, 0, 0);
        }
        SiteLattice.Cells cells = SiteLattice.cells(siteX, siteZ, spacing, CELL);
        int cellsX = cells.countX();
        int cellsZ = cells.countZ();
        int margin = ROCK_MARGIN;
        CoastalLand land = CoastalLand.sample(fine, stride, CELL, cells.firstX() - margin * CELL, cells.firstZ() - margin * CELL, cellsX + 2 * margin, cellsZ + 2 * margin);
        DemGrid grid = land.grid();
        int bestX = 0;
        int bestZ = 0;
        float bestRock = Float.NEGATIVE_INFINITY;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int j = margin; j < margin + cellsZ; j++) {
            for (int i = margin; i < margin + cellsX; i++) {
                int cell = grid.index(i, j);
                if (!coastal(land, cell)) {
                    continue;
                }
                float rock = rock(land, cell);
                if (rock < MIN_ROCK) {
                    continue;
                }
                double distance = Math.hypot(grid.blockX(cell) - targetX, grid.blockZ(cell) - targetZ);
                float bucket = bucket(rock);
                if (bucket > bestRock || bucket == bestRock && distance < bestDistance) {
                    bestRock = bucket;
                    bestDistance = distance;
                    bestX = grid.blockX(cell);
                    bestZ = grid.blockZ(cell);
                }
            }
        }
        boolean active = bestRock != Float.NEGATIVE_INFINITY;
        WindowKey owner = active ? WindowKey.containing(bestX, bestZ) : WindowKey.containing((int) Math.floor(targetX), (int) Math.floor(targetZ));
        return new Anchor(siteX, siteZ, owner, targetX, targetZ, active, bestX, bestZ);
    }

    static float bucket(float rock) {
        return (float) Math.floor(rock / 12f);
    }

    boolean coastal(CoastalLand land, int cell) {
        HydrologySampleBuffer samples = land.samples();
        return !samples.ocean()[cell] && samples.height()[cell] >= sea && (samples.permission()[cell] & HydrologySampleBuffer.ALLOW_STREAMS) != 0 && land.oceanSide(cell) >= 0;
    }

    float rock(CoastalLand land, int cell) {
        DemGrid grid = land.grid();
        int i = cell % grid.width();
        int j = cell / grid.width();
        float highest = Float.NEGATIVE_INFINITY;
        for (int dj = -ROCK_MARGIN; dj <= ROCK_MARGIN; dj++) {
            for (int di = -ROCK_MARGIN; di <= ROCK_MARGIN; di++) {
                int ni = i + di;
                int nj = j + dj;
                if (ni >= 0 && nj >= 0 && ni < grid.width() && nj < grid.depth() && di * di + dj * dj >= 4 && !land.samples().ocean()[grid.index(ni, nj)]) {
                    highest = Math.max(highest, land.samples().height()[grid.index(ni, nj)]);
                }
            }
        }
        return highest - sea;
    }

    List<Anchor> rivals(Anchor anchor) {
        double reach = 2D * config.length().max() + 2D * territory;
        return anchors.around(anchor.x(), anchor.z(), reach, config.spacing(), other -> other.active()
                && (other.siteX() != anchor.siteX() || other.siteZ() != anchor.siteZ()) && !crowded(other));
    }

    boolean inTerritory(Anchor anchor, List<Anchor> rivals, double x, double z) {
        double own = Math.hypot(x - anchor.x(), z - anchor.z());
        for (Anchor rival : rivals) {
            if (own + territory > Math.hypot(x - rival.x(), z - rival.z())) {
                return false;
            }
        }
        return true;
    }

    record Anchor(int siteX, int siteZ, WindowKey owner, double targetX, double targetZ, boolean active, int x, int z) {
    }
}
