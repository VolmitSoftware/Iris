package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.ArrayList;
import java.util.List;

/** The land of a dimension's regions. Regions that name the same dimension share one land. */
final class RegionLands implements LandRuntime {
    private static final int WIDTH = 16;
    /** Land that reaches fewer blocks than this above the world is cut off there. */
    private static final int CUT = 16;
    private static final int COLUMNS_BYTES = 5 * 4 * WIDTH * WIDTH;

    private final List<Land> lands;
    private final List<LandChunks> chunks;
    private final List<LandChunks> ownChunks;
    private final RegionPlan plan;
    private final LandBiomes biomes;
    private final LandCache<LandColumns> columns;
    private final int bottom;
    private final int top;
    private volatile int age;

    RegionLands(Options options) {
        IrisDimension dimension = options.dimension();
        bottom = dimension.getMinHeight();
        top = dimension.getMaxHeight();
        List<LandChunks> shared = options.shared() == null ? List.of() : ((RegionLands) options.shared()).chunks;
        List<Land> lands = new ArrayList<>();
        List<LandChunks> chunks = new ArrayList<>();
        List<IrisRegion> regions = options.regions().regions();
        int[] owners = new int[regions.size()];
        for (int region = 0; region < owners.length; region++) {
            owners[region] = land(lands, chunks, shared, regions.get(region).getLand().getDimension(), options);
        }
        this.lands = List.copyOf(lands);
        this.chunks = List.copyOf(chunks);
        ownChunks = this.chunks.stream().filter(land -> !shared.contains(land)).toList();
        biomes = new LandBiomes(chunks.stream().map(LandChunks::biomes).toList());
        plan = new RegionPlan(options.regions(), owners, new LandGrounds(this.lands, options.regions(),
                (land, chunkX, chunkZ) -> this.chunks.get(land).heights(chunkX, chunkZ), options.irisHeight(),
                dimension.getFluidHeight() + bottom, top), options.budget());
        columns = new LandCache<>("Land columns", options.budget(), made -> COLUMNS_BYTES, this::make);
    }

    /** The place of a dimension in the lands, where it is added when it is new. */
    private static int land(List<Land> lands, List<LandChunks> chunks, List<LandChunks> shared, String dimension, Options options) {
        for (Land land : lands) {
            if (land.dimension().equals(dimension)) {
                return land.id();
            }
        }
        int id = lands.size();
        LandChunks land = shared.stream().filter(known -> known.dimension().equals(dimension)).findFirst()
                .orElseGet(() -> new LandChunks(dimension, options.source().files(dimension), options.seed(), options.budget()));
        chunks.add(land);
        LandDimension source = land.source();
        int offset = source.hasSea() ? (int) options.dimension().getFluidHeight() + options.dimension().getMinHeight() - (source.seaLevel() - 1) : 0;
        int top = source.minY() + source.height() + offset;
        if (top >= options.dimension().getMaxHeight() + CUT) {
            int bottom = options.dimension().getMinHeight();
            int needed = bottom + Math.ceilDiv(top - bottom, IrisDimensionType.HEIGHT_STEP) * IrisDimensionType.HEIGHT_STEP;
            throw new IllegalStateException("The land of " + dimension + " reaches up to Y " + top + ", but the dimension "
                    + options.dimension().getLoadKey() + " ends at " + options.dimension().getMaxHeight()
                    + ". Raise dimensionHeight.max to at least " + needed + ".");
        }
        lands.add(new Land(id, dimension, source, offset));
        return id;
    }

    @Override
    public List<Land> lands() {
        return lands;
    }

    @Override
    public LandPlan plan() {
        return plan;
    }

    @Override
    public LandBiomes biomes() {
        return biomes;
    }

    @Override
    public LandColumns columns(int chunkX, int chunkZ) {
        LandPlan.Reach reach = plan.reach(chunkX, chunkZ);
        if (reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.BESIDE) {
            return null;
        }
        forgetOldColumns();
        return columns.get(chunkX, chunkZ);
    }

    @Override
    public boolean isMade(int chunkX, int chunkZ) {
        LandPlan.Reach reach = plan.reach(chunkX, chunkZ);
        if ((reach == LandPlan.Reach.BESIDE || reach == LandPlan.Reach.MIXED) && !plan.isBendMade(chunkX, chunkZ)) {
            return false;
        }
        forgetOldColumns();
        return reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.BESIDE || columns.has(chunkX, chunkZ);
    }

    private void forgetOldColumns() {
        int age = 0;
        for (LandChunks made : chunks) {
            age += made.age();
        }
        if (age != this.age) {
            columns.clear();
            this.age = age;
        }
    }

    private LandColumns make(int chunkX, int chunkZ) {
        LandColumns made = new LandColumns();
        LandBlocks[] blocks = new LandBlocks[lands.size()];
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                int owner = plan.owner(chunkX * WIDTH + x, chunkZ * WIDTH + z);
                if (owner == LandPlan.IRIS) {
                    continue;
                }
                if (blocks[owner] == null) {
                    blocks[owner] = chunks.get(owner).chunk(chunkX, chunkZ);
                }
                made.add(lands.get(owner), blocks[owner], LandMover.move(blocks[owner], plan::shift, x, z), x, z, bottom, top);
            }
        }
        return made;
    }

    @Override
    public LandBlocks chunk(Land land, int chunkX, int chunkZ) {
        return chunks.get(land.id()).chunk(chunkX, chunkZ);
    }

    @Override
    public LandColumn column(Land land, int blockX, int blockZ) {
        return chunks.get(land.id()).column(blockX, blockZ);
    }

    @Override
    public int floor(Land land, int blockX, int blockZ) {
        return chunks.get(land.id()).heights(blockX >> 4, blockZ >> 4).floor(blockX, blockZ);
    }

    @Override
    public int biome(Land land, int blockX, int landY, int blockZ) {
        return chunks.get(land.id()).biome(blockX, landY, blockZ);
    }

    @Override
    public ColumnMove move(int blockX, int blockZ) {
        int owner = plan.owner(blockX, blockZ);
        if (owner == LandPlan.IRIS) {
            throw new IllegalStateException("Column " + blockX + ", " + blockZ + " belongs to Iris");
        }
        return LandMover.move(chunks.get(owner).chunk(blockX >> 4, blockZ >> 4), plan::shift, blockX & WIDTH - 1, blockZ & WIDTH - 1);
    }

    @Override
    public LandPalette palette(Land land) {
        return chunks.get(land.id()).palette();
    }

    @Override
    public void beards(Beards beards) {
        for (Land land : lands) {
            chunks.get(land.id()).beards(beards == null ? null : (chunkX, chunkZ) -> beards.of(land, chunkX, chunkZ));
        }
    }

    @Override
    public void close() {
        columns.close();
        plan.close();
        ownChunks.forEach(LandChunks::close);
    }
}
