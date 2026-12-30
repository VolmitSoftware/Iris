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
    private static final int KEPT = 64;
    private static final long SALT_SITE = 0x4c53495445L;
    private static final long SALT_CORNER = 0x4c434f524e4552L;

    /** @param windows first chunks of the squares that are searched one after the other, as x and z in turn */
    private record Site(long id, boolean flooded, int[] windows, int chunks) {
        boolean holds(int x, int z) {
            for (int window = 0; window < windows.length; window += 2) {
                if (x >= windows[window] && x < windows[window] + chunks && z >= windows[window + 1] && z < windows[window + 1] + chunks) {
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
        Site site = site(cellX, cellZ);
        if (!site.holds(chunkX, chunkZ)) {
            return LavaCave.DRY;
        }
        long key = (long) cellX << 32 | cellZ & 0xffffffffL;
        LavaCave cave = known.get(key);
        return cave == null ? plan(key, site, true) : cave;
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
                for (int i = 0; i < site.windows.length; i += 2) {
                    int left = site.windows[i];
                    int top = site.windows[i + 1];
                    if (left <= maxX && left + site.chunks > minX && top <= maxZ && top + site.chunks > minZ) {
                        pending.accept(() -> plan(key, site, false));
                        break;
                    }
                }
            }
        }
    }

    private Site site(int cellX, int cellZ) {
        long id = CellHash.mix(seed, SALT_SITE, cellX, cellZ);
        boolean flooded = planner.floods(id);
        int chunks = flooded ? FLOODED_CHUNKS : CHUNKS;
        long corner = CellHash.mix(id, SALT_CORNER, 0, 0);
        int room = spacing - chunks + 1;
        int apart = Math.min(chunks, room / 2);
        int x = (int) ((corner >>> 40) % room);
        int z = (int) ((corner >>> 8 & 0xffffffL) % room);
        int firstX = cellX * spacing;
        int firstZ = cellZ * spacing;
        return new Site(id, flooded, new int[]{firstX + x, firstZ + z, firstX + (x + apart) % room, firstZ + z, firstX + x, firstZ + (z + apart) % room}, chunks);
    }

    /** The lava of the first square that takes some. A flooded cave is the largest one of all squares. */
    private LavaCave plan(Site site) {
        LavaCave best = LavaCave.DRY;
        for (int window = 0; window < site.windows().length && (site.flooded() || best == LavaCave.DRY); window += 2) {
            LavaCave cave = planner.plan(site.id(), site.windows()[window], site.windows()[window + 1], site.chunks());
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
                throw new IllegalStateException("The lava caves at chunk " + site.windows()[0] + "," + site.windows()[1] + " could not be planned.", failure.getCause());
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
