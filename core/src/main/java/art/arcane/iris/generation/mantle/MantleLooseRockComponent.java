package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.List;

/** Runs {@link LooseRock} once the caves of a chunk and its neighbours are carved, before anything is placed in them. */
@ComponentFlag(ReservedFlag.LOOSE_ROCK)
public final class MantleLooseRockComponent extends IrisMantleComponent {
    /** Blocks around a chunk within which a water cave may hold rock of a piece that reaches into the chunk. */
    static final int WATER_CAVE_REACH = LooseRock.WIDTH + WaterCaveCorridor.REACH;

    private static final ScratchPool<CarvedMask[]> MASKS = new ScratchPool<>(() -> new CarvedMask[9]);

    public MantleLooseRockComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.LOOSE_ROCK, 1);
    }

    @Override
    public MatterGenerationPhase getGenerationPhase() {
        return MatterGenerationPhase.TERRAIN;
    }

    @Override
    protected int computeRadius() {
        return 0;
    }

    @Override
    public int getInputRadius() {
        return LooseRock.WIDTH;
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.CAVE_ROCKS;
    }

    @Override
    @ChunkCoordinates
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (complex.allowsMantleChunkWrite(x, z)) {
            open(writer::acquireChunk, writer.getEngine().getWorld().minHeight(), writer.getMantle().getWorldHeight(), complex,
                    complex.getHydrologyRuntime().waterCaves(x, z, WATER_CAVE_REACH), x, z);
        }
    }

    /** The carved chunks around the one to sweep. */
    @FunctionalInterface
    interface Chunks {
        MantleChunk<Matter> at(int x, int z);
    }

    /** @param waterCaves the water caves within {@link #WATER_CAVE_REACH} that the caves were carved around */
    static void open(Chunks chunks, int minY, int height, IrisComplex complex, List<WaterCave> waterCaves, int x, int z) {
        MantleChunk<Matter> chunk = chunks.at(x, z);
        if (!isCarved(chunk)) {
            return;
        }
        CaveCellSink sink = new MantleCaveCellSink(chunk, height);
        CarvedMask[] masks = MASKS.borrow();
        try {
            Carved carved = new Carved(chunks, minY, height, complex, waterCaves, x, z, masks);
            new LooseRock(height, x << 4, z << 4, carved).sweep(
                    (int blockX, int y, int blockZ, MatterCavern cavern) -> sink.set(blockX & 15, y, blockZ & 15, cavern));
        } finally {
            MASKS.release(masks);
        }
    }

    private static boolean isCarved(MantleChunk<Matter> chunk) {
        for (int section = 0; section < chunk.sectionCount(); section++) {
            Matter matter = chunk.exists(section) ? chunk.get(section) : null;
            if (matter != null && matter.hasSlice(MatterCavern.class)) {
                return true;
            }
        }
        return false;
    }

    private static final class Carved implements LooseRock.Terrain {
        private static final int UNKNOWN = -1;

        private final Chunks source;
        private final IrisComplex complex;
        private final int chunkX;
        private final int chunkZ;
        private final int minY;
        private final int height;
        private final SubterrainPlanner planner;
        private final List<SubterrainPlan> rooms;
        private final List<WaterCave> waterCaves;
        private final WaterCaveCorridor[] corridors = new WaterCaveCorridor[9];
        @SuppressWarnings("unchecked")
        private final MantleChunk<Matter>[] chunks = new MantleChunk[9];
        private final CarvedMask[] masks;
        private int snapshots;

        private Carved(Chunks source, int minY, int height, IrisComplex complex, List<WaterCave> waterCaves, int chunkX, int chunkZ,
                       CarvedMask[] masks) {
            this.masks = masks;
            this.source = source;
            this.complex = complex;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minY = minY;
            this.height = height;
            this.planner = complex.getSubterrainPlanner();
            this.rooms = planner == null || planner.isEmpty() ? List.of()
                    : planner.plansForBounds((chunkX - 1) << 4, (chunkZ - 1) << 4, ((chunkX + 2) << 4) - 1, ((chunkZ + 2) << 4) - 1);
            this.waterCaves = waterCaves;
        }

        /** Unknown in a chunk that already stands in the world, so rock reaching into it is left as it is. */
        @Override
        public int top(int x, int z) {
            if (!complex.allowsMantleChunkWrite(x >> 4, z >> 4) || chunk(x, z).isFlagged(MantleFlag.REAL)) {
                return UNKNOWN;
            }
            int surface = (int) Math.round(complex.getHeightStream().getDouble(x, z));
            Terrain3DColumn shaped = complex.hasTerrain3D() ? complex.terrainColumn(x, z) : null;
            return shaped == null || !shaped.shaped() ? surface : Math.min(surface, shaped.floor(0));
        }

        @Override
        public MatterCavern cavern(int x, int y, int z) {
            return TerrainMatterView.get(chunk(x, z), x, y, z, MatterCavern.class);
        }

        @Override
        public int carvedFrom(int x, int y, int z) {
            return mask(x, z).carvedFrom(x, y, z);
        }

        @Override
        public int rockFrom(int x, int y, int z) {
            return mask(x, z).rockFrom(x, y, z);
        }

        @Override
        public boolean owned(int x, int y, int z) {
            if (!waterCaves.isEmpty() && corridor(x, z).openness(x & 15, y, z & 15) <= 0D) {
                return true;
            }
            if (rooms.isEmpty()) {
                return false;
            }
            SubterrainCell cell = planner.sample(rooms, x, y + minY, z);
            return cell.solid() && cell.room().reservedSolid();
        }

        private WaterCaveCorridor corridor(int x, int z) {
            int slot = slot(x, z);
            if (corridors[slot] == null) {
                corridors[slot] = WaterCaveCorridor.of(waterCaves, x >> 4, z >> 4);
            }
            return corridors[slot];
        }

        private CarvedMask mask(int x, int z) {
            int slot = slot(x, z);
            if ((snapshots & (1 << slot)) == 0) {
                masks[slot] = CarvedMask.snapshot(chunk(x, z), height, masks[slot]);
                snapshots |= 1 << slot;
            }
            return masks[slot];
        }

        private MantleChunk<Matter> chunk(int x, int z) {
            int slot = slot(x, z);
            if (chunks[slot] == null) {
                chunks[slot] = source.at(x >> 4, z >> 4);
            }
            return chunks[slot];
        }

        private int slot(int x, int z) {
            return ((z >> 4) - chunkZ + 1) * 3 + (x >> 4) - chunkX + 1;
        }
    }
}
