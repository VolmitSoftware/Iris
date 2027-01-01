package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.HydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.land.LandPlan;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongFunction;

/**
 * The land of other dimensions as ground without Iris' water: the land, Iris' ground that bends towards it, room for half a river beside that,
 * and pockets without a sea that the land shuts in. Every answer depends on the place alone, never on the part of the map that asks.
 */
public final class LandWall implements ClosedGround {
    /** Squares along one side of the widest pocket that counts as shut in. */
    private static final int POCKET = 64;
    /** Squares along one side of a sheet. */
    private static final int SHEET = 16;
    private static final int CHUNK = 16;
    private static final int CAPACITY = 4096;
    /** The last side is followed first. The planner asks in this direction, so the ground ahead is needed anyway. */
    private static final int[] AROUND_X = {0, -1, 1, 0};
    private static final int[] AROUND_Z = {-1, 0, 0, 1};

    private final LandPlan plan;
    private final HydrologyTerrainSource ground;
    private final int margin;
    private final Map<Long, BitSet> nearLand = sheets();
    private final Map<Long, BitSet> closed = sheets();

    private static Map<Long, BitSet> sheets() {
        return Caffeine.newBuilder().maximumSize(CAPACITY).<Long, BitSet>build().asMap();
    }

    /** @param widestRiver blocks from the middle of the widest river to the end of its water */
    public LandWall(LandPlan plan, HydrologyTerrainSource ground, float widestRiver) {
        this.plan = Objects.requireNonNull(plan, "plan");
        this.ground = Objects.requireNonNull(ground, "ground");
        this.margin = Math.ceilDiv((int) Math.ceil(widestRiver), CHUNK) * CHUNK;
    }

    public static LandWall of(LandPlan plan, HydrologyTerrainSource ground, HydrologySettings settings) {
        float widest = 0f;
        for (HydrologyTier tier : settings.tiers()) {
            widest = Math.max(widest, tier.wetHalfWidth(tier.maxHalfWidth()));
        }
        return new LandWall(plan, ground, widest);
    }

    @Override
    public boolean contains(int x, int z) {
        int squareX = Math.floorDiv(x + SQUARE / 2, SQUARE);
        int squareZ = Math.floorDiv(z + SQUARE / 2, SQUARE);
        return known(closed, sheet(squareX, squareZ), this::withPockets).get(place(squareX, squareZ));
    }

    /** Callers that need the same sheet at once wait for the one that makes it. */
    private static BitSet known(Map<Long, BitSet> sheets, long key, LongFunction<BitSet> maker) {
        BitSet sheet = sheets.get(key);
        if (sheet != null) {
            return sheet;
        }
        return sheets.computeIfAbsent(key, maker::apply);
    }

    private static long pack(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private static long sheet(int squareX, int squareZ) {
        return pack(Math.floorDiv(squareX, SHEET), Math.floorDiv(squareZ, SHEET));
    }

    private static int place(int squareX, int squareZ) {
        return Math.floorMod(squareZ, SHEET) * SHEET + Math.floorMod(squareX, SHEET);
    }

    private boolean isNearLand(int squareX, int squareZ) {
        return known(nearLand, sheet(squareX, squareZ), this::nearLand).get(place(squareX, squareZ));
    }

    /** Reads where land lies, but never measures how far. That would take the exact border of every place in reach. */
    private BitSet nearLand(long key) {
        int firstX = (int) (key >> 32) * SHEET;
        int firstZ = (int) key * SHEET;
        int around = plan.border() + margin + SQUARE / 2;
        BitSet near = new BitSet(SHEET * SHEET);
        for (int tileZ = Math.floorDiv(firstZ * SQUARE - around, SQUARE); tileZ * SQUARE < (firstZ + SHEET - 1) * SQUARE + around; tileZ++) {
            for (int tileX = Math.floorDiv(firstX * SQUARE - around, SQUARE); tileX * SQUARE < (firstX + SHEET - 1) * SQUARE + around; tileX++) {
                int x = tileX * SQUARE;
                int z = tileZ * SQUARE;
                if (plan.touches(x, z, x + SQUARE - 1, z + SQUARE - 1)) {
                    closeAround(near, firstX, firstZ, x, z);
                }
            }
        }
        return near;
    }

    /** Closes the squares of a sheet that are near to land in a tile of 64 blocks. */
    private void closeAround(BitSet near, int firstX, int firstZ, int tileX, int tileZ) {
        for (int chunkZ = tileZ; chunkZ < tileZ + SQUARE; chunkZ += CHUNK) {
            for (int chunkX = tileX; chunkX < tileX + SQUARE; chunkX += CHUNK) {
                if (!plan.touches(chunkX, chunkZ, chunkX + CHUNK - 1, chunkZ + CHUNK - 1)) {
                    continue;
                }
                for (int square = near.nextClearBit(0); square < SHEET * SHEET; square = near.nextClearBit(square + 1)) {
                    long apartX = apart((firstX + square % SHEET) * SQUARE, chunkX);
                    long apartZ = apart((firstZ + square / SHEET) * SQUARE, chunkZ);
                    if (apartX * apartX + apartZ * apartZ <= (long) plan.border() * plan.border()) {
                        near.set(square);
                    }
                }
            }
        }
    }

    /** Blocks along one axis from a chunk to the margin around the square with this middle. */
    private int apart(int middle, int chunk) {
        int half = SQUARE / 2 + margin;
        return Math.max(0, Math.max(middle - half - (chunk + CHUNK - 1), chunk - (middle + half - 1)));
    }

    private BitSet withPockets(long key) {
        int firstX = (int) (key >> 32) * SHEET;
        int firstZ = (int) key * SHEET;
        BitSet result = (BitSet) known(nearLand, key, this::nearLand).clone();
        BitSet seen = (BitSet) result.clone();
        for (int square = seen.nextClearBit(0); square < SHEET * SHEET; square = seen.nextClearBit(square + 1)) {
            BitSet part = part(seen, square);
            if (isShutIn(firstX + square % SHEET, firstZ + square / SHEET)) {
                result.or(part);
            }
            seen.or(part);
        }
        return result;
    }

    /** The squares of a sheet that hang together with one of them inside the sheet. */
    private static BitSet part(BitSet taken, int start) {
        BitSet part = new BitSet(SHEET * SHEET);
        Deque<Integer> open = new ArrayDeque<>();
        part.set(start);
        open.push(start);
        while (!open.isEmpty()) {
            int square = open.pop();
            for (int side = 0; side < AROUND_X.length; side++) {
                int x = square % SHEET + AROUND_X[side];
                int z = square / SHEET + AROUND_Z[side];
                int next = z * SHEET + x;
                if (x >= 0 && z >= 0 && x < SHEET && z < SHEET && !taken.get(next) && !part.get(next)) {
                    part.set(next);
                    open.push(next);
                }
            }
        }
        return part;
    }

    /** Follows the open ground around a square until it is wider than a pocket or all of it is known. */
    private boolean isShutIn(int startX, int startZ) {
        Set<Long> pocket = new HashSet<>();
        Deque<Long> open = new ArrayDeque<>();
        open.push(pack(startX, startZ));
        int minX = startX;
        int minZ = startZ;
        int maxX = startX;
        int maxZ = startZ;
        while (!open.isEmpty()) {
            long square = open.pop();
            int x = (int) (square >> 32);
            int z = (int) square;
            if (pocket.contains(square) || isNearLand(x, z)) {
                continue;
            }
            BitSet judged = closed.get(sheet(x, z));
            if (judged != null) {
                return judged.get(place(x, z));
            }
            pocket.add(square);
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxZ = Math.max(maxZ, z);
            if (maxX - minX >= POCKET || maxZ - minZ >= POCKET) {
                return false;
            }
            for (int side = 0; side < AROUND_X.length; side++) {
                int nextX = x + AROUND_X[side];
                int nextZ = z + AROUND_Z[side];
                BitSet beside = closed.get(sheet(nextX, nextZ));
                if (beside != null && !beside.get(place(nextX, nextZ))) {
                    return false;
                }
                open.push(pack(nextX, nextZ));
            }
        }
        return !holdsSea(pocket);
    }

    private boolean holdsSea(Set<Long> squares) {
        int[] xs = squares.stream().mapToInt(square -> (int) (square >> 32) * SQUARE).toArray();
        int[] zs = squares.stream().mapToInt(square -> square.intValue() * SQUARE).toArray();
        HydrologySampleBuffer samples = new HydrologySampleBuffer(xs.length);
        ground.sample(xs, zs, samples, true);
        for (boolean ocean : samples.ocean()) {
            if (ocean) {
                return true;
            }
        }
        return false;
    }
}
