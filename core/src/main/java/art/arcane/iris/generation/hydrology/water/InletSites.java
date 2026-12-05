package art.arcane.iris.generation.hydrology.water;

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
 * The sea inlet sites: one anchor per lattice site at the open coast cell nearest its hashed target, the window that
 * owns it, and the territory between neighbouring inlets.
 */
final class InletSites {
    private static final int CELL = WindowPlanner.CELL;
    private static final int MEMO_SITES = 4096;
    private static final int FOREIGN_SITES = 3;
    private static final long SALT_DENSITY = 0x5449444c444eL;
    private static final long SALT_TARGET_X = 0x5449444c5458L;
    private static final long SALT_TARGET_Z = 0x5449444c545aL;

    private final HydrologySettings settings;
    private final HydrologySettings.SeaInlets config;
    private final HeightLattice fine;
    private final int stride;
    private final long seed;
    private final float gradedHeight;
    private final float territory;
    private final SiteMemo<Anchor> anchors = new SiteMemo<>(MEMO_SITES, this::locate);

    InletSites(HydrologySettings settings, HeightLattice fine, float gradedHeight, float territory) {
        this.settings = settings;
        this.config = settings.underground().seaInlets();
        this.fine = fine;
        this.stride = CELL / fine.cell();
        this.seed = settings.seed();
        this.gradedHeight = gradedHeight;
        this.territory = territory;
    }

    boolean foreignArmMayReach(WindowKey window, double x, double z, float clearance) {
        if (!config.enabled() || settings.density() <= 0f) {
            return false;
        }
        int spacing = config.spacing();
        int centreX = Math.floorDiv((int) Math.floor(x), spacing);
        int centreZ = Math.floorDiv((int) Math.floor(z), spacing);
        double nearest = Double.POSITIVE_INFINITY;
        double second = Double.POSITIVE_INFINITY;
        double nearestForeign = Double.POSITIVE_INFINITY;
        boolean nearestIsForeign = false;
        for (int siteZ = centreZ - FOREIGN_SITES; siteZ <= centreZ + FOREIGN_SITES; siteZ++) {
            for (int siteX = centreX - FOREIGN_SITES; siteX <= centreX + FOREIGN_SITES; siteX++) {
                Anchor anchor = anchors.at(siteX, siteZ);
                if (!anchor.active()) {
                    continue;
                }
                double distance = Math.hypot(x - anchor.x(), z - anchor.z());
                boolean foreign = !anchor.owner().equals(window);
                if (foreign) {
                    nearestForeign = Math.min(nearestForeign, distance);
                }
                if (distance < nearest) {
                    second = nearest;
                    nearest = distance;
                    nearestIsForeign = foreign;
                } else if (distance < second) {
                    second = distance;
                }
            }
        }
        if (nearestForeign == Double.POSITIVE_INFINITY) {
            return false;
        }
        double others = nearestIsForeign && nearestForeign == nearest ? second : nearest;
        return nearestForeign + territory - 2D * clearance <= others;
    }

    List<Anchor> own(WindowKey window) {
        int spacing = config.spacing();
        int minSiteX = Math.floorDiv(window.wx() * WindowKey.SIZE, spacing);
        int maxSiteX = Math.floorDiv((window.wx() + 1) * WindowKey.SIZE - 1, spacing);
        int minSiteZ = Math.floorDiv(window.wz() * WindowKey.SIZE, spacing);
        int maxSiteZ = Math.floorDiv((window.wz() + 1) * WindowKey.SIZE - 1, spacing);
        List<Anchor> own = new ArrayList<>();
        for (int siteZ = minSiteZ; siteZ <= maxSiteZ; siteZ++) {
            for (int siteX = minSiteX; siteX <= maxSiteX; siteX++) {
                Anchor anchor = anchors.at(siteX, siteZ);
                if (anchor.active() && anchor.owner().equals(window)) {
                    own.add(anchor);
                }
            }
        }
        return own;
    }

    private Anchor locate(int siteX, int siteZ) {
        int spacing = config.spacing();
        SiteLattice.Target target = SiteLattice.target(seed, SALT_TARGET_X, SALT_TARGET_Z, siteX, siteZ, spacing);
        double targetX = target.x();
        double targetZ = target.z();
        WindowKey owner = WindowKey.containing((int) Math.floor(targetX), (int) Math.floor(targetZ));
        if (SiteLattice.thinnedOut(seed, SALT_DENSITY, siteX, siteZ, settings.density())) {
            return new Anchor(siteX, siteZ, owner, targetX, targetZ, false, 0, 0);
        }
        SiteLattice.Cells cells = SiteLattice.cells(siteX, siteZ, spacing, CELL);
        CoastalLand land = CoastalLand.sample(fine, stride, CELL, cells.firstX() - CELL, cells.firstZ() - CELL, cells.countX() + 2, cells.countZ() + 2);
        DemGrid grid = land.grid();
        int bestX = 0;
        int bestZ = 0;
        double best = Double.POSITIVE_INFINITY;
        for (int j = 1; j <= cells.countZ(); j++) {
            for (int i = 1; i <= cells.countX(); i++) {
                int cell = grid.index(i, j);
                int mouth = open(land, cell) ? land.oceanNeighbour(cell) : -1;
                if (mouth < 0 || !owner.equals(WindowKey.containing(grid.blockX(mouth), grid.blockZ(mouth)))) {
                    continue;
                }
                double distance = Math.hypot(grid.blockX(cell) - targetX, grid.blockZ(cell) - targetZ);
                if (distance < best) {
                    best = distance;
                    bestX = grid.blockX(cell);
                    bestZ = grid.blockZ(cell);
                }
            }
        }
        return new Anchor(siteX, siteZ, owner, targetX, targetZ, best != Double.POSITIVE_INFINITY, bestX, bestZ);
    }

    List<Anchor> rivals(Anchor anchor) {
        double reach = 2D * (config.length().max() + 2 * CELL) + territory;
        return anchors.around(anchor.x(), anchor.z(), reach, config.spacing(), other -> other.active()
                && (other.siteX() != anchor.siteX() || other.siteZ() != anchor.siteZ()));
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

    boolean open(CoastalLand land, int cell) {
        HydrologySampleBuffer samples = land.samples();
        float height = samples.height()[cell];
        return !samples.ocean()[cell] && height >= settings.seaLevel() + 1 && height <= settings.seaLevel() + gradedHeight
                && (samples.permission()[cell] & HydrologySampleBuffer.ALLOW_STREAMS) != 0;
    }

    record Anchor(int siteX, int siteZ, WindowKey owner, double targetX, double targetZ, boolean active, int x, int z) {
    }
}
