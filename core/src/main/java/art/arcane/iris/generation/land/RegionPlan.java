package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisRegion;

/** The plan of an Iris dimension whose regions have land. */
final class RegionPlan implements LandPlan, AutoCloseable {
    private static final double DRY_BLOCKS = 15D;

    private final LandRegions regions;
    private final int border;
    private final LandDistances distances;
    private final LandDifferences differences;
    private final LandMeetings meetings;
    private final LandShifts shifts;
    private final IrisBend bend;

    /** @param owners the land of each region of {@code regions} */
    RegionPlan(LandRegions regions, int[] owners, LandGrounds grounds, MemoryBudget budget) {
        this.regions = regions;
        border = regions.regions().stream().mapToInt(region -> region.getLand().getBorder()).max().orElseThrow();
        distances = new LandDistances(regions, owners, border, budget);
        differences = new LandDifferences(this, distances, grounds, budget);
        LandLimits limits = new LandLimits(this, grounds);
        meetings = new LandMeetings(this, distances, grounds, limits, budget);
        shifts = new LandShifts(this, distances, differences, meetings, limits, grounds, budget);
        bend = new IrisBend(this, distances, shifts, grounds, budget);
    }

    @Override
    public int border() {
        return border;
    }

    @Override
    public Reach reach(int chunkX, int chunkZ) {
        return distances.reach(chunkX, chunkZ);
    }

    @Override
    public int owner(int blockX, int blockZ) {
        return distances.owner(regions.number(blockX, blockZ));
    }

    @Override
    public int single(int blockX, int blockZ) {
        IrisRegion region = regions.single(blockX, blockZ);
        return region == null ? IRIS : distances.owner(regions.number(region));
    }

    @Override
    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        for (int tileX = minX >> 6; tileX <= maxX >> 6; tileX++) {
            for (int tileZ = minZ >> 6; tileZ <= maxZ >> 6; tileZ++) {
                LandRegions.Cells tile = regions.tile(tileX, tileZ);
                if (tile.isUniform() ? tile.at(0, 0) != LandRegions.NONE
                        : touches(tile, minX - (tileX << 6), minZ - (tileZ << 6), maxX - (tileX << 6), maxZ - (tileZ << 6))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean touches(LandRegions.Cells tile, int minX, int minZ, int maxX, int maxZ) {
        for (int cellX = Math.max(minX, 0) >> 2; cellX <= Math.min(maxX, LandRegions.TILE - 1) >> 2; cellX++) {
            for (int cellZ = Math.max(minZ, 0) >> 2; cellZ <= Math.min(maxZ, LandRegions.TILE - 1) >> 2; cellZ++) {
                if (tile.at(cellX, cellZ) != LandRegions.NONE) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public int distance(int blockX, int blockZ) {
        return distances.at(blockX, blockZ);
    }

    @Override
    public int shift(int blockX, int blockZ) {
        return shifts.at(blockX, blockZ);
    }

    @Override
    public double irisHeight(int blockX, int blockZ, double natural) {
        return owner(blockX, blockZ) == IRIS ? bend.height(blockX, blockZ, natural) : natural;
    }

    /** Whether the ground of Iris in a chunk is there without making the slopes at the border. */
    boolean isBendMade(int chunkX, int chunkZ) {
        return bend.isMade(chunkX, chunkZ);
    }

    @Override
    public double waterWeight(int blockX, int blockZ) {
        return owner(blockX, blockZ) != IRIS ? 0D : Math.min((distance(blockX, blockZ) - 1D) / DRY_BLOCKS, 1D);
    }

    @Override
    public void close() {
        distances.close();
        differences.close();
        meetings.close();
        shifts.close();
        bend.close();
    }
}
