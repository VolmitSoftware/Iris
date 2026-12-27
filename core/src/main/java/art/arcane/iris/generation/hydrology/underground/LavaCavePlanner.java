package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Floods the best hollow of the deep caves in a square of chunks with lava, and leads streams and falls into it. */
final class LavaCavePlanner {
    /** Open cave above the highest lake that streams and falls may start in. */
    static final int HEADROOM = 30;
    private static final int TRIES = 6;
    private static final int MOST_BLOCKS = 60_000;
    private static final int STRUCTURE_ROOM = 16;
    private static final int BIOME_STEP = 24;
    private static final double LEAST_HEADROOM = 0.6D;
    private static final long SALT_CHOICE = 0x4c43484f494345L;
    private static final long SALT_FLOOD = 0x4c464c4f4f44L;
    private static final long SALT_COUNT = 0x4c434f554e54L;

    private record Lake(IntArrayList blocks, int level, int surface) {
    }

    private final HydrologySettings.LavaCaves config;
    private final DeepCarving carving;
    private final CaveBlocks blocks;
    private final int lowest;
    private final int highest;

    /** @param worldBottom world height of the lowest block */
    LavaCavePlanner(HydrologySettings.LavaCaves config, DeepCarving carving, CaveBlocks blocks, int worldBottom) {
        this.config = Objects.requireNonNull(config, "config");
        this.carving = Objects.requireNonNull(carving, "carving");
        this.blocks = Objects.requireNonNull(blocks, "blocks");
        this.lowest = Math.max(2, config.height().min() - worldBottom);
        this.highest = config.height().max() - worldBottom;
    }

    LavaCave plan(long id, int chunkX, int chunkZ, int chunks) {
        DeepCaves caves = DeepCaves.read(carving, chunkX, chunkZ, chunks, highest + HEADROOM);
        Lake lake = lake(caves, id, floods(id));
        if (lake == null) {
            return LavaCave.DRY;
        }
        for (int index : lake.blocks()) {
            caves.set(index, DeepCaves.SOURCE);
        }
        LavaWorks works = new LavaWorks(caves);
        LavaFalls falls = new LavaFalls(caves, works, id);
        IntArrayList streams = new LavaRuns(caves, works, id, lake.level()).add(lake.blocks(), count(config.streams(), id, 1));
        for (int start : streams) {
            falls.ontoStream(start);
        }
        falls.ontoLake(lake.blocks(), lake.level(), count(config.falls(), id, 2));
        LavaIslands islands = new LavaIslands(caves, id, lake.blocks(), lake.level());
        islands.raise();
        islands.crust(config.crustCover());
        LavaCave cave = finish(caves, id, lake.surface());
        return clear(cave, chunkX, chunkZ, chunks, lake.level()) ? cave : LavaCave.DRY;
    }

    /** Whether the place floods the largest cave it finds. */
    boolean floods(long id) {
        return CellHash.unit(CellHash.mix(id, SALT_FLOOD, 0, 0)) < config.floodChance();
    }

    private Lake lake(DeepCaves caves, long id, boolean flooded) {
        int largest = flooded ? config.floodArea() : config.area().max();
        List<CaveHollows.Hollow> hollows = new ArrayList<>(CaveHollows.find(caves, highest, config.area().min()));
        hollows.removeIf(hollow -> hollow.level() < lowest);
        hollows.sort(Comparator.comparingDouble((CaveHollows.Hollow hollow) -> -Math.min(hollow.widest(), largest) * (flooded ? 1D : luck(caves, id, hollow.deepest())))
                .thenComparingInt(CaveHollows.Hollow::deepest));
        for (int trial = 0; trial < Math.min(TRIES, hollows.size()); trial++) {
            CaveHollows.Hollow hollow = hollows.get(trial);
            Lake best = level(caves, hollow, largest);
            if (best != null && fits(caves, best)) {
                return best;
            }
        }
        return null;
    }

    /** Whether the caves around the whole lake take lava and no structure lies close to it. */
    private boolean fits(DeepCaves caves, Lake lake) {
        LongOpenHashSet chunks = new LongOpenHashSet();
        int surface = 0;
        for (int index : lake.blocks()) {
            int x = caves.minX + caves.x(index);
            int z = caves.minZ + caves.z(index);
            if (caves.y(index) != lake.level()) {
                continue;
            }
            if (surface++ % BIOME_STEP == 0 && !carving.takesLava(x, lake.level(), z)
                    || chunks.add((long) (x >> 4) << 32 | (z >> 4) & 0xffffffffL) && carving.structureBelow(x >> 4, z >> 4, lake.level() + STRUCTURE_ROOM)) {
                return false;
            }
        }
        return true;
    }

    private static double luck(DeepCaves caves, long id, int index) {
        return 0.55D + 0.45D * CellHash.unit(CellHash.mix(id ^ caves.y(index), SALT_CHOICE, caves.minX + caves.x(index), caves.minZ + caves.z(index)));
    }

    /** The surface that gives a wide lake with banks to stand on. */
    private Lake level(DeepCaves caves, CaveHollows.Hollow hollow, int largest) {
        RisingLava lava = RisingLava.in(caves, hollow.deepest(), hollow.level(), MOST_BLOCKS);
        int best = -1;
        int area = 0;
        double worth = 0D;
        for (int level = Math.max(lowest, lava.bottom()); level <= lava.highest(); level++) {
            int surface = lava.surface(level);
            if (surface < config.area().min() || surface > largest) {
                continue;
            }
            double value = surface * (0.5D + Math.min(0.5D, (double) lava.banks(level) / surface));
            if (value > worth && headroom(caves, lava.blocks(level), level) >= LEAST_HEADROOM) {
                best = level;
                area = surface;
                worth = value;
            }
        }
        return best < 0 ? null : new Lake(lava.blocks(best), best, area);
    }

    /** The share of a surface that one can look across. */
    private static double headroom(DeepCaves caves, IntArrayList blocks, int level) {
        int surface = 0;
        int free = 0;
        for (int index : blocks) {
            if (caves.y(index) == level) {
                surface++;
                if (caves.open(index + caves.layer) && caves.open(index + 2 * caves.layer) && caves.open(index + 3 * caves.layer)) {
                    free++;
                }
            }
        }
        return surface == 0 ? 0D : (double) free / surface;
    }

    private static int count(HydrologySettings.IntRange range, long id, int number) {
        return range.min() + (int) (CellHash.unit(CellHash.mix(id, SALT_COUNT, number, 0)) * (range.max() - range.min() + 1));
    }

    private LavaCave finish(DeepCaves caves, long id, int surface) {
        String fluid = config.fluid();
        HydrologyCaveCell source = new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, fluid);
        HydrologyCaveCell fall = new HydrologyCaveCell(HydrologyCaveAction.POOL_FALL, fluid);
        HydrologyCaveCell lip = new HydrologyCaveCell(HydrologyCaveAction.POOL_LIP, fluid);
        HydrologyCaveCell air = new HydrologyCaveCell(HydrologyCaveAction.POOL_AIR, fluid);
        HydrologyCaveCell guard = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, fluid);
        IntArrayList planned = caves.planned();
        Int2ObjectLinkedOpenHashMap<NativeBlockState> baked = new LavaShore(caves, config, blocks, id).bake(planned);
        LavaCave cave = new LavaCave(caves.minX, caves.minZ, caves.span, surface);
        Int2ObjectLinkedOpenHashMap<HydrologyCaveCell> walls = new Int2ObjectLinkedOpenHashMap<>();
        for (int index : planned) {
            byte mark = caves.at(index);
            HydrologyCaveCell cell;
            if (mark == DeepCaves.SOURCE) {
                cell = source;
                for (int side = 0; side < 5; side++) {
                    int beside = index + (side < 4 ? caves.side(side) : -caves.layer);
                    if (caves.at(beside) == DeepCaves.ROCK) {
                        walls.put(beside, guard);
                    }
                }
            } else if (mark == DeepCaves.FALL) {
                cell = fall;
            } else if (mark == DeepCaves.LIP) {
                cell = lip;
            } else if (mark == DeepCaves.CLEARED) {
                cell = air;
            } else {
                NativeBlockState block = blocks.solid(mark == DeepCaves.CRUST ? config.crust() : config.shore(),
                        caves.minX + caves.x(index), caves.y(index), caves.minZ + caves.z(index));
                HydrologyCaveAction action = mark == DeepCaves.CRUST ? HydrologyCaveAction.POOL_CRUST : HydrologyCaveAction.POOL_LINING;
                cell = block != null ? new HydrologyCaveCell(action, fluid, block) : mark == DeepCaves.CRUST ? source : guard;
            }
            add(cave, caves, index, cell);
        }
        for (Int2ObjectLinkedOpenHashMap.Entry<NativeBlockState> entry : baked.int2ObjectEntrySet()) {
            walls.put(entry.getIntKey(), new HydrologyCaveCell(HydrologyCaveAction.POOL_LINING, fluid, entry.getValue()));
        }
        for (Int2ObjectLinkedOpenHashMap.Entry<HydrologyCaveCell> entry : walls.int2ObjectEntrySet()) {
            add(cave, caves, entry.getIntKey(), entry.getValue());
        }
        cave.close();
        return cave;
    }

    private static void add(LavaCave cave, DeepCaves caves, int index, HydrologyCaveCell cell) {
        cave.add(caves.minX + caves.x(index), caves.y(index), caves.minZ + caves.z(index), cell);
    }

    private boolean clear(LavaCave cave, int chunkX, int chunkZ, int chunks, int level) {
        for (int x = chunkX; x < chunkX + chunks; x++) {
            for (int z = chunkZ; z < chunkZ + chunks; z++) {
                if (cave.touches(x, z) && carving.structureBelow(x, z, level + STRUCTURE_ROOM)) {
                    return false;
                }
            }
        }
        return true;
    }
}
