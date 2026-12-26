package art.arcane.iris.generation.land;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.WeightedStream;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.Arrays;
import java.util.List;

/**
 * Where the regions with land show, in cells of 4 x 4 blocks, and what Iris would make there on its own. Outside of land
 * both are the same.
 */
public final class LandRegions implements AutoCloseable {
    static final int TILE = 64;
    static final int CELL = 4;
    static final int CELLS = TILE / CELL;
    static final int NONE = -1;

    private final ProceduralStream<IrisRegion> picked;
    private final ProceduralStream<IrisRegion> others;
    private final List<IrisRegion> regions;
    private final Cells[] uniform;
    private final LandCache<Cells> tiles;

    public LandRegions(Options options) {
        picked = options.picked();
        regions = List.copyOf(options.withLand());
        BareRegion bare = options.bare();
        others = bare != null ? ProceduralStream.of((x, z) -> bare.region(), Interpolated.of(value -> 0D, value -> bare.region()))
                : options.dimension().hasWeightedRegions() ? new WeightedStream<>(options.noise(), new KList<>(options.files()
                .weightedRegions(options.dimension()).stream().filter(region -> region.value().getLand() == null).toList()))
                : new RarityStream<>(options.noise(), without(options.files().regions(options.dimension())));
        uniform = new Cells[regions.size() + 1];
        Arrays.setAll(uniform, region -> new Cells(region - 1, null));
        tiles = new LandCache<>("Land regions", options.budget(), Cells::bytes, this::cells);
    }

    /** Whether Iris has no region of its own to show where the dimension's noise picks land. */
    public static boolean needsBare(IrisDimension dimension, TerrainFiles files) {
        return without(files.regions(dimension)).isEmpty();
    }

    private static KList<IrisRegion> without(KList<IrisRegion> regions) {
        return new KList<>(regions.stream().filter(region -> region.getLand() == null).toList());
    }

    /** The regions with land. */
    public List<IrisRegion> regions() {
        return regions;
    }

    /** The region with land that shows at a block, or null. */
    public IrisRegion at(int blockX, int blockZ) {
        int region = number(blockX, blockZ);
        return region == NONE ? null : regions.get(region);
    }

    /** The same as {@link #at} for places far apart. It remembers nothing around them. */
    public IrisRegion single(int blockX, int blockZ) {
        IrisRegion region = ofCell(blockX >> 2, blockZ >> 2);
        return region.getLand() == null ? null : region;
    }

    /** The place in {@link #regions} of the region that shows, or {@link #NONE}. */
    int number(int blockX, int blockZ) {
        return tile(blockX >> 6, blockZ >> 6).at(blockX >> 2 & CELLS - 1, blockZ >> 2 & CELLS - 1);
    }

    /** The cells of a square of 64 blocks. */
    Cells tile(int tileX, int tileZ) {
        return tiles.get(tileX, tileZ);
    }

    /** The region that Iris makes at a place when no region has land. */
    public IrisRegion own(double x, double z) {
        IrisRegion region = picked.get(x, z);
        if (region.getLand() == null) {
            return region;
        }
        region = ofCell((int) Math.floor(x) >> 2, (int) Math.floor(z) >> 2);
        return region.getLand() == null ? region : others.get(x, z);
    }

    /** Regions with the same content are equal, so they are told apart by their keys. */
    int number(IrisRegion region) {
        for (int number = 0; number < regions.size(); number++) {
            if (regions.get(number).getLoadKey().equals(region.getLoadKey())) {
                return number;
            }
        }
        throw new IllegalStateException("Region '" + region.getLoadKey() + "' has land but was not prepared");
    }

    private IrisRegion ofCell(int cellX, int cellZ) {
        return picked.get(cellX * (double) CELL + 2D, cellZ * (double) CELL + 2D);
    }

    private Cells cells(int tileX, int tileZ) {
        short[] cells = new short[CELLS * CELLS];
        boolean same = true;
        for (int cellX = 0; cellX < CELLS; cellX++) {
            for (int cellZ = 0; cellZ < CELLS; cellZ++) {
                IrisRegion region = ofCell(tileX * CELLS + cellX, tileZ * CELLS + cellZ);
                short number = (short) (region.getLand() == null ? NONE : number(region));
                cells[cellX * CELLS + cellZ] = number;
                same &= number == cells[0];
            }
        }
        return same ? uniform[cells[0] + 1] : new Cells(NONE, cells);
    }

    @Override
    public void close() {
        tiles.close();
    }

    /**
     * @param picked   the region that the dimension's noise and image maps pick, with or without land
     * @param noise    the noise that the dimension's regions are picked with
     * @param withLand all regions that {@code picked} can answer and that have land
     * @param bare     what shows where the dimension has only regions with land, or null
     */
    public record Options(IrisDimension dimension, TerrainFiles files, ProceduralStream<Double> noise, ProceduralStream<IrisRegion> picked,
                          List<IrisRegion> withLand, BareRegion bare, MemoryBudget budget) {
    }

    /** The region in each cell of a square, with {@code number} for all of them where they are the same. */
    static final class Cells {
        private final int number;
        private final short[] numbers;

        private Cells(int number, short[] numbers) {
            this.number = number;
            this.numbers = numbers;
        }

        boolean isUniform() {
            return numbers == null;
        }

        int at(int cellX, int cellZ) {
            return numbers == null ? number : numbers[cellX * CELLS + cellZ];
        }

        private int bytes() {
            return numbers == null ? 0 : numbers.length * Short.BYTES;
        }
    }

    /** A region of one biome without hills, for a dimension that leaves Iris nothing else. It never shows. */
    public record BareRegion(IrisRegion region, IrisBiome biome) {
        private static final String KEY = "none";

        public static BareRegion create() {
            IrisRegion region = new IrisRegion();
            region.setLoadKey(KEY);
            region.setName(KEY);
            IrisBiome biome = new IrisBiome();
            biome.setLoadKey(KEY);
            biome.setName(KEY);
            biome.setGenerators(new KList<>());
            return new BareRegion(region, biome.setInferredType(InferredType.LAND));
        }
    }
}
