package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.concurrent.GenerationWait;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;

import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The places with lava deep under the ground. Each lies in its own cell of a grid and is planned as a whole when the first of
 * its chunks asks, from the carving alone, so every chunk gets the same answer in any order.
 */
public final class LavaCaves {
    private static final int CHUNKS = 6;
    private static final int FLOODED_CHUNKS = 8;
    private static final int WINDOWS = 3;
    private static final int KEPT = 64;
    private static final long SALT_SITE = 0x4c53495445L;
    private static final long SALT_CORNER = 0x4c434f524e4552L;

    /**
     * A place and the three squares of chunks that are searched for it one after the other.
     *
     * @param x       first chunk of the first and the third square
     * @param z       first chunk of the first and the second square
     * @param besideX first chunk of the second square
     * @param besideZ first chunk of the third square
     */
    private record Site(long id, boolean flooded, int chunks, int x, int z, int besideX, int besideZ) {
        int x(int window) {
            return window == 1 ? besideX : x;
        }

        int z(int window) {
            return window == 2 ? besideZ : z;
        }

        boolean touches(int minX, int minZ, int maxX, int maxZ) {
            for (int window = 0; window < WINDOWS; window++) {
                int left = x(window);
                int top = z(window);
                if (left <= maxX && left + chunks > minX && top <= maxZ && top + chunks > minZ) {
                    return true;
                }
            }
            return false;
        }
    }

    private final LavaCavePlanner planner;
    private final long seed;
    private final int spacing;
    private final int highest;
    private final ConcurrentClockCache<LavaCave> known = new ConcurrentClockCache<>(KEPT);
    private final ConcurrentHashMap<Long, CompletableFuture<LavaCave>> planning = new ConcurrentHashMap<>();

    /** @param worldBottom world height of the lowest block */
    public LavaCaves(HydrologySettings.LavaCaves config, DeepCarving carving, CaveBlocks blocks, long seed, int worldBottom) {
        this.planner = new LavaCavePlanner(config, carving, blocks, worldBottom);
        this.seed = seed;
        this.spacing = Math.max(FLOODED_CHUNKS, Math.round(config.spacing() / 16F));
        this.highest = config.height().max() - worldBottom + LavaCavePlanner.HEADROOM;
    }

    /** Whether the lava of any place, or the room around it, takes up the block. */
    public boolean holds(int x, int y, int z) {
        return y < highest && at(x >> 4, z >> 4).holds(x, y, z);
    }

    /** The lava that reaches into the chunk, or {@link LavaCave#DRY}. */
    public LavaCave at(int chunkX, int chunkZ) {
        int cellX = Math.floorDiv(chunkX, spacing);
        int cellZ = Math.floorDiv(chunkZ, spacing);
        if (!searches(cellX, cellZ, chunkX, chunkZ)) {
            return LavaCave.DRY;
        }
        long key = (long) cellX << 32 | cellZ & 0xffffffffL;
        LavaCave cave = known.get(key);
        return cave == null ? plan(key, site(cellX, cellZ), true) : cave;
    }

    /** Each intersecting site has one owner, even where several of its search squares overlap the region. */
    public void prepare(int minX, int minZ, int maxX, int maxZ, Consumer<Runnable> pending) {
        for (int z = Math.floorDiv(minZ, spacing); z <= Math.floorDiv(maxZ, spacing); z++) {
            for (int x = Math.floorDiv(minX, spacing); x <= Math.floorDiv(maxX, spacing); x++) {
                long key = (long) x << 32 | z & 0xffffffffL;
                if (known.get(key) != null || planning.containsKey(key)) {
                    continue;
                }
                Site site = site(x, z);
                if (site.touches(minX, minZ, maxX, maxZ)) {
                    pending.accept(() -> plan(key, site, false));
                }
            }
        }
    }

    /** Whether a square of the cell's place holds the chunk. Asked for single blocks, so it makes no {@link Site}. */
    private boolean searches(int cellX, int cellZ, int chunkX, int chunkZ) {
        long id = id(cellX, cellZ);
        int chunks = chunks(planner.floods(id));
        long corner = corner(id);
        boolean inX = within(chunkX, windowX(corner, cellX, chunks, false), chunks);
        boolean inZ = within(chunkZ, windowZ(corner, cellZ, chunks, false), chunks);
        return inX && (inZ || within(chunkZ, windowZ(corner, cellZ, chunks, true), chunks))
                || inZ && within(chunkX, windowX(corner, cellX, chunks, true), chunks);
    }

    private Site site(int cellX, int cellZ) {
        long id = id(cellX, cellZ);
        boolean flooded = planner.floods(id);
        int chunks = chunks(flooded);
        long corner = corner(id);
        return new Site(id, flooded, chunks, windowX(corner, cellX, chunks, false), windowZ(corner, cellZ, chunks, false),
                windowX(corner, cellX, chunks, true), windowZ(corner, cellZ, chunks, true));
    }

    private long id(int cellX, int cellZ) {
        return CellHash.mix(seed, SALT_SITE, cellX, cellZ);
    }

    private static long corner(long id) {
        return CellHash.mix(id, SALT_CORNER, 0, 0);
    }

    private static int chunks(boolean flooded) {
        return flooded ? FLOODED_CHUNKS : CHUNKS;
    }

    private int windowX(long corner, int cellX, int chunks, boolean beside) {
        return window(corner >>> 40, cellX, chunks, beside);
    }

    private int windowZ(long corner, int cellZ, int chunks, boolean beside) {
        return window(corner >>> 8 & 0xffffffL, cellZ, chunks, beside);
    }

    /** First chunk of a square along one axis. The one beside it wraps around in the cell and overlaps it where the cell is narrow. */
    private int window(long place, int cell, int chunks, boolean beside) {
        int room = spacing - chunks + 1;
        int offset = (int) (place % room);
        return cell * spacing + (beside ? (offset + Math.min(chunks, room / 2)) % room : offset);
    }

    private static boolean within(int chunk, int first, int chunks) {
        return chunk >= first && chunk < first + chunks;
    }

    /** The lava of the first square that takes some. A flooded cave is the largest one of all squares. */
    private LavaCave plan(Site site) {
        LavaCave best = LavaCave.DRY;
        for (int window = 0; window < WINDOWS && (site.flooded() || best == LavaCave.DRY); window++) {
            LavaCave cave = planner.plan(site.id(), site.x(window), site.z(window), site.chunks());
            if (cave.surface() > best.surface()) {
                best = cave;
            }
        }
        return best;
    }

    /** One thread plans, the others that need the place wait for it. Planning never asks for another place. */
    private LavaCave plan(long key, Site site, boolean required) {
        CompletableFuture<LavaCave> claim = new CompletableFuture<>();
        CompletableFuture<LavaCave> running = planning.putIfAbsent(key, claim);
        if (running != null) {
            if (!required) {
                return LavaCave.DRY;
            }
            try {
                GenerationWait.beforeJoin(running);
                return running.join();
            } catch (CompletionException failure) {
                throw new IllegalStateException("The lava caves at chunk " + site.x() + "," + site.z() + " could not be planned.", failure.getCause());
            }
        }
        try {
            LavaCave cave = known.get(key);
            if (cave == null) {
                cave = known.putIfAbsent(key, plan(site));
            }
            claim.complete(cave);
            return cave;
        } catch (RuntimeException | Error failure) {
            claim.completeExceptionally(failure);
            throw failure;
        } finally {
            planning.remove(key, claim);
        }
    }
}
