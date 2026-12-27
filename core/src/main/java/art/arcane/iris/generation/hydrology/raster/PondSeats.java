package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.LatticeGround;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps ponds in the land that the rivers leave. Rivers cut their valleys after the ponds are planned, and a pond on the way would be left
 * standing in a wall of its own.
 */
final class PondSeats {
    /** Blocks around a pond whose ground may not lie under its water. */
    private static final int REACH = 6;
    private static final double BANK = 2.5D;
    /** Past the bank the land may fall away by one block for so many. */
    private static final double FALL_LENGTH = 3D;
    private static final int SPACING = 2;
    /** Share of the ground around a pond that may lie lower, as beside the river that leaves it. */
    private static final double OUTLET = 0.1D;
    private static final int SMOOTHING = 16;

    private final HydrologySettings settings;
    private final HeightLattice lattice;
    private final ReachGeometry.Lookup brinks;
    private final ContourProfile profile;

    PondSeats(HydrologySettings settings, HeightLattice lattice, ReachGeometry.Lookup brinks) {
        this.settings = settings;
        this.lattice = lattice;
        this.brinks = brinks;
        this.profile = new ContourProfile(settings.seed());
    }

    /** The rivers around a pond that run lower than its water, or none where no river can cut the land under it. */
    List<Reach> near(PondMask mask, int level, ReachIndex index) {
        int minX = minX(mask);
        int minZ = minZ(mask);
        List<Reach> near = new ArrayList<>();
        index.reachesIn(minX, minZ, maxX(mask), maxZ(mask), near);
        int water = WaterHeads.standing(level, settings.seaLevel());
        return near.stream().anyMatch(reach -> reach.grade()[reach.grade().length - 1] < water) ? near : List.of();
    }

    private static int minX(PondMask mask) {
        return mask.originX() - (mask.step() >> 1) - REACH;
    }

    private static int minZ(PondMask mask) {
        return mask.originZ() - (mask.step() >> 1) - REACH;
    }

    private static int maxX(PondMask mask) {
        return minX(mask) + mask.width() * mask.step() + 2 * REACH - 1;
    }

    private static int maxZ(PondMask mask) {
        return minZ(mask) + mask.depth() * mask.step() + 2 * REACH - 1;
    }

    /** The highest level up to {@code level} at which the land around the pond holds its water. */
    int level(PondMask mask, int level, List<Reach> near) {
        int minX = minX(mask);
        int minZ = minZ(mask);
        int maxX = maxX(mask);
        int maxZ = maxZ(mask);
        ReachSegments segments = new ReachSegments(64, true);
        for (Reach reach : near) {
            segments.addNear(reach, minX, minZ, maxX, maxZ, ChunkWaterRaster.MAX_SHORE_DISTANCE + 1f);
        }
        if (segments.isEmpty()) {
            return level;
        }
        LatticeGround natural = LatticeGround.of(lattice, minX - SMOOTHING, minZ - SMOOTHING, maxX + SMOOTHING, maxZ + SMOOTHING);
        ContourBanks banks = new ContourBanks(settings, brinks, profile,
                new SmoothGround(natural::height, minX, minZ, Math.max(maxX - minX, maxZ - minZ) + 1));
        MaskEdges edges = new MaskEdges(MaskEdges.Kind.WATER);
        edges.collect(mask, minX, minZ, maxX, maxZ);
        ReachCursor cursor = new ReachCursor(brinks);
        IntArrayList held = new IntArrayList();
        for (int z = minZ; z <= maxZ; z += SPACING) {
            for (int x = minX; x <= maxX; x += SPACING) {
                double away = edges.distance(0, x, z);
                if (away == 0D || away > REACH) {
                    continue;
                }
                segments.nearest(x, z, ReachSegments.Scope.SHORE, cursor);
                banks.keepWet(cursor);
                if (cursor.channel.reach == null) {
                    int fall = (int) Math.round(Math.max(0D, away - BANK) / FALL_LENGTH);
                    held.add((int) Math.round(ground(banks, cursor, natural.height(x, z))) + fall);
                }
            }
        }
        if (held.isEmpty()) {
            return level;
        }
        held.sort(null);
        int lowest = held.getInt((int) (held.size() * OUTLET));
        return lowest < WaterHeads.standing(level, settings.seaLevel()) ? Math.max(settings.seaLevel(), lowest) : level;
    }

    private double ground(ContourBanks banks, ReachCursor cursor, double exact) {
        if (!cursor.contourBanks.isEmpty()) {
            return banks.shape(cursor.contourBanks, cursor.valleyStretches, exact).ground();
        }
        return exact;
    }
}
