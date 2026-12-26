package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.Arrays;

/** How far it is from each column to the next one of another owner. */
final class LandDistances implements AutoCloseable {
    private static final int TILE = LandRegions.TILE;
    private static final int CELL = LandRegions.CELL;
    private static final int CELLS = LandRegions.CELLS;
    private static final int CHUNKS = TILE / 16;
    private static final int FAR = 1 << 20;
    private static final LandPlan.Reach[] REACHES = LandPlan.Reach.values();

    private final LandRegions regions;
    private final int[] owners;
    private final int limit;
    private final int margin;
    private final LandCache<Distances> tiles;

    /**
     * @param owners the land of each region of {@code regions}
     * @param limit  the distance in blocks from which on nothing is near
     */
    LandDistances(LandRegions regions, int[] owners, int limit, MemoryBudget budget) {
        this.regions = regions;
        this.owners = owners;
        this.limit = limit;
        margin = Math.ceilDiv(limit, TILE);
        tiles = new LandCache<>("Land borders", budget, Distances::bytes, this::measure);
    }

    int owner(int region) {
        return region == LandRegions.NONE ? LandPlan.IRIS : owners[region];
    }

    /** The square of the distance, or {@link Integer#MAX_VALUE} out of reach. */
    int squareAt(int blockX, int blockZ) {
        int[] blocks = tiles.get(blockX >> 6, blockZ >> 6).blocks;
        return blocks == null ? Integer.MAX_VALUE : blocks[(blockX & TILE - 1) * TILE + (blockZ & TILE - 1)];
    }

    int at(int blockX, int blockZ) {
        int square = squareAt(blockX, blockZ);
        return square == Integer.MAX_VALUE ? square : (int) Math.round(Math.sqrt(square));
    }

    /** Whether nothing in a square of 64 blocks is near to another owner. */
    boolean isAlone(int tileX, int tileZ) {
        return tiles.get(tileX, tileZ).blocks == null;
    }

    LandPlan.Reach reach(int chunkX, int chunkZ) {
        return tiles.get(chunkX >> 2, chunkZ >> 2).reaches[(chunkX & CHUNKS - 1) * CHUNKS + (chunkZ & CHUNKS - 1)];
    }

    private Distances measure(int tileX, int tileZ) {
        int size = 2 * margin + 1;
        LandRegions.Cells own = regions.tile(tileX, tileZ);
        boolean alone = own.isUniform();
        int owner = owner(own.at(0, 0));
        LandRegions.Cells[] around = new LandRegions.Cells[size * size];
        for (int place = 0; place < around.length; place++) {
            around[place] = regions.tile(tileX + place / size - margin, tileZ + place % size - margin);
            alone &= around[place].isUniform() && owner(around[place].at(0, 0)) == owner;
        }
        if (alone) {
            return Distances.alone(owner == LandPlan.IRIS ? LandPlan.Reach.IRIS : LandPlan.Reach.LAND);
        }
        int width = size * CELLS;
        int[] cells = new int[width * width];
        for (int cellX = 0; cellX < width; cellX++) {
            for (int cellZ = 0; cellZ < width; cellZ++) {
                cells[cellX * width + cellZ] = owner(around[cellX / CELLS * size + cellZ / CELLS].at(cellX % CELLS, cellZ % CELLS));
            }
        }
        int[] blocks = new int[TILE * TILE];
        int first = margin * CELLS;
        for (int cell = 0; cell < CELLS * CELLS; cell++) {
            int measured = cells[(first + cell / CELLS) * width + first + cell % CELLS];
            if (blocks[cell / CELLS * CELL * TILE + cell % CELLS * CELL] == 0) {
                measure(measured, cells, width, blocks);
            }
        }
        return new Distances(blocks, reaches(cells, width, blocks));
    }

    /** Fills in the squared distances of all columns of an owner. */
    private void measure(int owner, int[] cells, int width, int[] blocks) {
        int first = margin * CELLS;
        // How far each row of blocks along X lies from the next foreign cell of each row of cells.
        int[] sides = new int[width * TILE];
        int[] row = new int[width];
        for (int cellZ = 0; cellZ < width; cellZ++) {
            for (int cellX = 0; cellX < width; cellX++) {
                row[cellX] = cells[cellX * width + cellZ];
            }
            sideways(owner, row, first, sides, cellZ * TILE);
        }
        for (int x = 0; x < TILE; x++) {
            for (int z = 0; z < TILE; z++) {
                if (cells[(first + x / CELL) * width + first + z / CELL] == owner) {
                    blocks[x * TILE + z] = nearest(sides, width, x, first * CELL + z);
                }
            }
        }
    }

    private static void sideways(int owner, int[] row, int first, int[] sides, int from) {
        Arrays.fill(sides, from, from + TILE, FAR);
        int last = -FAR;
        for (int cellX = 0; cellX < first + CELLS; cellX++) {
            if (row[cellX] != owner) {
                last = (cellX - first) * CELL + CELL - 1;
            }
            for (int x = Math.max((cellX - first) * CELL, 0); x < (cellX - first + 1) * CELL; x++) {
                sides[from + x] = Math.min(sides[from + x], Math.max(x - last, 0));
            }
        }
        last = FAR;
        for (int cellX = row.length - 1; cellX >= first; cellX--) {
            if (row[cellX] != owner) {
                last = (cellX - first) * CELL;
            }
            for (int x = (cellX - first) * CELL; x < Math.min((cellX - first + 1) * CELL, TILE); x++) {
                sides[from + x] = Math.min(sides[from + x], Math.max(last - x, 0));
            }
        }
    }

    private int nearest(int[] sides, int width, int x, int z) {
        int cellZ = z / CELL;
        long best = (long) limit * limit + 1;
        for (int step = 0; step < width; step++) {
            // The rows of a step lie at least this far away.
            long apart = Math.max(step * CELL - CELL + 1, 0);
            if (apart * apart >= best) {
                break;
            }
            for (int side = -1; side <= (step == 0 ? -1 : 1); side += 2) {
                int rowZ = cellZ + side * step;
                if (rowZ < 0 || rowZ >= width) {
                    continue;
                }
                long across = sides[rowZ * TILE + x];
                long along = step == 0 ? 0 : side < 0 ? z - (rowZ * CELL + CELL - 1) : rowZ * CELL - z;
                best = Math.min(best, across * across + along * along);
            }
        }
        return best > (long) limit * limit ? Integer.MAX_VALUE : (int) best;
    }

    private LandPlan.Reach[] reaches(int[] cells, int width, int[] blocks) {
        LandPlan.Reach[] reaches = new LandPlan.Reach[CHUNKS * CHUNKS];
        int first = margin * CELLS;
        for (int chunk = 0; chunk < reaches.length; chunk++) {
            int cellX = first + chunk / CHUNKS * CELL;
            int cellZ = first + chunk % CHUNKS * CELL;
            int land = 0;
            for (int cell = 0; cell < CELL * CELL; cell++) {
                land += cells[(cellX + cell / CELL) * width + cellZ + cell % CELL] == LandPlan.IRIS ? 0 : 1;
            }
            reaches[chunk] = land == CELL * CELL ? LandPlan.Reach.LAND : land > 0 ? LandPlan.Reach.MIXED
                    : isNear(blocks, chunk / CHUNKS * 16, chunk % CHUNKS * 16) ? LandPlan.Reach.BESIDE : LandPlan.Reach.IRIS;
        }
        return reaches;
    }

    private static boolean isNear(int[] blocks, int fromX, int fromZ) {
        for (int x = fromX; x < fromX + 16; x++) {
            for (int z = fromZ; z < fromZ + 16; z++) {
                if (blocks[x * TILE + z] != Integer.MAX_VALUE) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void close() {
        tiles.close();
    }

    /** @param blocks the squares of the distances by X, then Z, with the largest number for what is out of reach, or null when all of it is */
    private record Distances(int[] blocks, LandPlan.Reach[] reaches) {
        private static final Distances[] ALONE = new Distances[REACHES.length];

        static {
            Arrays.setAll(ALONE, reach -> {
                LandPlan.Reach[] reaches = new LandPlan.Reach[CHUNKS * CHUNKS];
                Arrays.fill(reaches, REACHES[reach]);
                return new Distances(null, reaches);
            });
        }

        private static Distances alone(LandPlan.Reach reach) {
            return ALONE[reach.ordinal()];
        }

        private int bytes() {
            return blocks == null ? 0 : 4 * blocks.length;
        }
    }
}
