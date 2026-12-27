package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandCells;
import art.arcane.iris.generation.land.LandMissingException;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The biomes that a world shows in the land of other dimensions, as the server knows them. Every answer is null for a
 * column of Iris and for a world without land. A land comes with the id of its generation runtime, which stays known until
 * {@link #evictRuntime}. Thread-safe.
 */
public final class LandBiomeHolders<H> {
    /** No structure of the game starts in this biome. */
    private static final String NOWHERE = "minecraft:the_void";
    private static final int CELL = 4;
    private static final int WIDTH = 16;

    private final Function<String, H> server;
    private final Map<Integer, Known<H>> known = new ConcurrentHashMap<>();

    /** @param server finds a biome by its key, or null */
    public LandBiomeHolders(Function<String, H> server) {
        this.server = Objects.requireNonNull(server);
    }

    /** Every biome that the land of a world can show. */
    public Set<H> possible(int runtimeId, LandRuntime runtime) {
        Set<H> possible = new LinkedHashSet<>();
        if (runtime != null) {
            known(runtimeId, runtime).lands.forEach(possible::addAll);
        }
        return possible;
    }

    /** The biome in which no structure of the game starts. */
    public H nowhere() {
        return find("the game", NOWHERE);
    }

    /** What Iris' own pass for structures finds in a column of land, whose structures come from its own dimension. */
    public H nowhere(int runtimeId, LandRuntime runtime, int blockX, int blockZ) {
        return runtime == null || runtime.plan().owner(blockX, blockZ) == LandPlan.IRIS ? null : known(runtimeId, runtime).nowhere;
    }

    /** The biome of a block without making its chunk. Near a border the depths can differ a little from the finished chunk. */
    public H at(int runtimeId, LandRuntime runtime, int blockX, int worldY, int blockZ) {
        int owner = runtime == null ? LandPlan.IRIS : runtime.plan().owner(blockX, blockZ);
        if (owner == LandPlan.IRIS) {
            return null;
        }
        Land land = runtime.lands().get(owner);
        int landY = LandCells.middle(worldY) - land.offset() - runtime.plan().shift(blockX, blockZ);
        int bottom = land.source().minY();
        int biome = runtime.biome(land, blockX, Math.clamp(landY, bottom, bottom + land.source().height() - 1), blockZ);
        return known(runtimeId, runtime).lands.get(owner).get(biome);
    }

    /** The biomes of a finished chunk, or null when all of it is Iris. */
    public Chunk<H> chunk(int runtimeId, LandRuntime runtime, int chunkX, int chunkZ) {
        if (runtime == null) {
            return null;
        }
        LandPlan.Reach reach = runtime.plan().reach(chunkX, chunkZ);
        return reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.BESIDE ? null : new Chunk<>(runtime, known(runtimeId, runtime).lands, chunkX, chunkZ);
    }

    public void evictRuntime(int runtimeId) {
        known.remove(runtimeId);
    }

    public void clear() {
        known.clear();
    }

    private Known<H> known(int runtimeId, LandRuntime runtime) {
        Known<H> current = known.get(runtimeId);
        if (current == null || current.runtime != runtime) {
            current = new Known<>(runtime, nowhere(), runtime.lands().stream()
                    .map(land -> land.source().biomes().stream().map(biome -> find(land.dimension(), biome.id())).toList()).toList());
            known.put(runtimeId, current);
        }
        return current;
    }

    private H find(String dimension, String biome) {
        H holder = server.apply(biome);
        if (holder == null) {
            throw new LandMissingException(dimension, List.of("the biome " + biome));
        }
        return holder;
    }

    /** @param lands the biomes of each land by their numbers */
    private record Known<H>(LandRuntime runtime, H nowhere, List<List<H>> lands) {
    }

    /** Belongs to one thread. */
    public static final class Chunk<H> {
        private final LandRuntime runtime;
        private final List<List<H>> lands;
        private final int chunkX;
        private final int chunkZ;
        private final Column<?>[] columns = new Column<?>[CELL * CELL];

        private Chunk(LandRuntime runtime, List<List<H>> lands, int chunkX, int chunkZ) {
            this.runtime = runtime;
            this.lands = lands;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        /** @param cellX the cell of four blocks in the chunk, 0 to 3 */
        @SuppressWarnings("unchecked")
        public H at(int cellX, int worldY, int cellZ) {
            Column<H> column = (Column<H>) columns[cellZ * CELL + cellX];
            if (column == null) {
                column = column(cellX, cellZ);
                columns[cellZ * CELL + cellX] = column;
            }
            return column.at(cellX, worldY, cellZ);
        }

        private Column<H> column(int cellX, int cellZ) {
            int blockX = chunkX * WIDTH + cellX * CELL;
            int blockZ = chunkZ * WIDTH + cellZ * CELL;
            int owner = runtime.plan().owner(blockX, blockZ);
            if (owner == LandPlan.IRIS) {
                return new Column<>(null, null, 0, null);
            }
            Land land = runtime.lands().get(owner);
            ColumnMove move = runtime.move(LandCells.middle(blockX), LandCells.middle(blockZ));
            return new Column<>(runtime.chunk(land, chunkX, chunkZ), move, land.offset(), lands.get(owner));
        }
    }

    /** @param blocks null for a column of Iris */
    private record Column<H>(LandBlocks blocks, ColumnMove move, int offset, List<H> biomes) {
        private H at(int cellX, int worldY, int cellZ) {
            return blocks == null ? null : biomes.get(LandCells.biome(blocks, move, offset, cellX, worldY, cellZ));
        }
    }
}
