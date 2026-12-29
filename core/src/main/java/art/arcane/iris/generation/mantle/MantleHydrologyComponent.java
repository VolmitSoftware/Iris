package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyUnderground;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
import art.arcane.iris.generation.hydrology.underground.CarvedTerrain;
import art.arcane.iris.generation.hydrology.underground.CaveBlocks;
import art.arcane.iris.generation.hydrology.underground.CaveCrevasses;
import art.arcane.iris.generation.hydrology.underground.CavePolicies;
import art.arcane.iris.generation.hydrology.underground.CavePoolFiller;
import art.arcane.iris.generation.hydrology.underground.CaveRunoff;
import art.arcane.iris.generation.hydrology.underground.CaveSpringPlacer;
import art.arcane.iris.generation.hydrology.underground.LavaCaves;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveRasterizer;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

@ComponentFlag(ReservedFlag.RIVER_HYDROLOGY)
public final class MantleHydrologyComponent extends IrisMantleComponent {
    static final int PRIORITY = 2;
    static final int NO_WATER = Integer.MIN_VALUE;
    private static final int CHUNK = 16;
    private static final int GRID = CHUNK + 2;
    private static final int[] SIDES = {1, -1, GRID, -GRID};
    private static final WaterCaveRasterizer WATER_CAVES = new WaterCaveRasterizer();

    private volatile Boolean crevasses;
    private volatile DeepLava lava;

    private record DeepLava(IrisComplex complex, LavaCaves caves) {
    }

    public MantleHydrologyComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.RIVER_HYDROLOGY, PRIORITY);
    }

    @Override
    public void hotload() {
        super.hotload();
        crevasses = null;
        lava = null;
    }

    @Override
    public MatterGenerationPhase getGenerationPhase() {
        return MatterGenerationPhase.TERRAIN;
    }

    @Override
    protected int computeRadius() {
        return caveWaterActive() ? CavePoolFiller.REACH : 0;
    }

    @Override
    public int getInputRadius() {
        return caveWaterActive() ? CavePoolFiller.REACH : 0;
    }

    @Override
    public int getStructureReach() {
        return caveWaterActive() ? MantleCarvedTerrain.STRUCTURE_ROOM_CHUNKS : -1;
    }

    public static boolean isEnabledFor(IrisDimension dimension) {
        IrisHydrology hydrology = dimension.getHydrology();
        return dimension.isUseMantle() && hydrology != null && hydrology.isEnabled()
                && !dimension.getDisabledComponents().contains(ReservedFlag.RIVER_HYDROLOGY);
    }

    private boolean caveWaterActive() {
        EngineMantle mantle = getEngineMantle();
        Engine engine = mantle == null ? null : mantle.getEngine();
        IrisDimension dimension = engine == null ? null : engine.getDimension();
        if (dimension == null || !isEnabledFor(dimension) || !dimension.isCarvingEnabled()
                || dimension.getDisabledComponents().contains(ReservedFlag.CARVED)) {
            return false;
        }
        IrisHydrologyUnderground underground = dimension.getHydrology().getUnderground();
        return underground.getCavePools().isEnabled() || underground.getCaveSprings().isEnabled() || underground.getLavaCaves().isEnabled()
                || crevasses(dimension, engine);
    }

    private boolean crevasses(IrisDimension dimension, Engine engine) {
        Boolean known = crevasses;
        if (known == null) {
            known = CavePolicies.crevasses(dimension, engine);
            crevasses = known;
        }
        return known;
    }

    /** Null where the dimension has no lava caves. */
    private LavaCaves lavaCaves(Engine engine, IrisComplex complex, HydrologySettings settings) {
        if (!settings.underground().lavaCaves().enabled() || engine.getDimension().getTerrainTransform() != null) {
            return null;
        }
        DeepLava known = lava;
        if (known == null || known.complex() != complex) {
            synchronized (this) {
                known = lava;
                if (known == null || known.complex() != complex) {
                    known = new DeepLava(complex, new LavaCaves(settings.underground().lavaCaves(),
                            new DeepCaveCarving(engine, complex, settings.underground().lavaCaves().fluid()),
                            CaveBlocks.of(settings.seed(), PackRuntime.of(engine)), settings.seed(), engine.getWorld().minHeight()));
                    lava = known;
                }
            }
        }
        return known.caves();
    }

    /** Plan from transient carved copies. No writer for a live chunk is acquired here. */
    public void prepareLava(ChunkArea area, Consumer<Runnable> pending) {
        Engine engine = getEngineMantle().getEngine();
        IrisComplex complex = engine.getComplex();
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        if (runtime.enabled() && caveWaterActive()) {
            LavaCaves caves = lavaCaves(engine, complex, runtime.settings());
            if (caves != null) {
                caves.prepare(area.minX(), area.minZ(), area.maxX(), area.maxZ(), pending);
            }
        }
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.WATER;
    }

    @Override
    public void generateLayer(MantleWriter writer, int chunkX, int chunkZ, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsMantleChunkWrite(chunkX, chunkZ)) {
            return;
        }
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        ChunkWaterRaster own = CaveCeilingMask.ready(runtime.raster(chunkX, chunkZ), chunkX, chunkZ);
        writeWaterCaves(writer, complex, runtime, chunkX, chunkZ);
        generateFalls(writer, complex, runtime, own, chunkX, chunkZ);
        if (runtime.enabled() && caveWaterActive()) {
            HydrologySettings settings = runtime.settings();
            Engine engine = getEngineMantle().getEngine();
            CavePolicies policies = runtime.cavePolicies();
            CaveBlocks blocks = policies.empty() ? CaveBlocks.NONE : CaveBlocks.of(settings.seed(), PackRuntime.of(engine));
            LavaCaves lavaCaves = lavaCaves(engine, complex, settings);
            if (lavaCaves != null) {
                lavaCaves.at(chunkX, chunkZ).write(chunkX, chunkZ, writer);
            }
            CarvedTerrain[] opened = new CarvedTerrain[1];
            Supplier<CarvedTerrain> carved = () -> {
                if (opened[0] == null) {
                    opened[0] = new MantleCarvedTerrain(writer, complex, engine, lavaCaves, chunkX, chunkZ);
                }
                return opened[0];
            };
            new CavePoolFiller(settings, policies, blocks, engine.getWorld().minHeight()).fill(chunkX, chunkZ, carved, writer, settings.seed());
            new CaveCrevasses(policies, blocks).open(chunkX, chunkZ, carved, writer, settings.seed());
            CaveRunoff.inlet(chunkX, chunkZ, own, carved, writer, settings);
            new CaveSpringPlacer(settings).place(chunkX, chunkZ, carved, writer, settings.seed());
        }
    }

    static void writeWaterCaves(MantleWriter writer, IrisComplex complex, HydrologyRuntime runtime, int chunkX, int chunkZ) {
        List<WaterCave> caves = runtime.waterCaves(chunkX, chunkZ, WaterCaveRasterizer.MEETING);
        if (!caves.isEmpty()) {
            WATER_CAVES.write(caves, chunkX, chunkZ, writer, () -> closedToWaterCaves(complex, runtime, chunkX, chunkZ,
                    () -> writer.getEngine().getWorld().minHeight()));
        }
    }

    /** The blocks of a chunk that its water caves and their walls take up, with heights counted from the bottom of the world. */
    public static WaterCaveRasterizer.Blocked waterCaveBlocks(IrisComplex complex, int chunkX, int chunkZ, int minimumY) {
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        List<WaterCave> caves = runtime.waterCaves(chunkX, chunkZ, WaterCaveRasterizer.MEETING);
        return caves.isEmpty() ? WaterCaveRasterizer.Blocked.NOWHERE
                : WaterCaveRasterizer.taken(caves, chunkX, chunkZ, () -> closedToWaterCaves(complex, runtime, chunkX, chunkZ, () -> minimumY));
    }

    /** Keeps water caves under rivers, lakes and the sea floor. */
    private static WaterCaveRasterizer.Blocked closedToWaterCaves(IrisComplex complex, HydrologyRuntime runtime, int chunkX, int chunkZ,
                                                                  IntSupplier worldBottom) {
        int shell = WaterCaveRasterizer.SHELL;
        int around = WaterCaveRasterizer.MEETING;
        int span = CHUNK + 2 * around;
        int originX = (chunkX << 4) - around;
        int originZ = (chunkZ << 4) - around;
        boolean[] historical = new boolean[9];
        for (int slot = 0; slot < historical.length; slot++) {
            historical[slot] = complex.isHistoricalChunk(chunkX + slot % 3 - 1, chunkZ + slot / 3 - 1);
        }
        SubterrainPlanner planner = complex.getSubterrainPlanner();
        List<SubterrainPlan> plans = planner == null || planner.isEmpty() ? List.of()
                : planner.plansForBounds(originX, originZ, originX + span - 1, originZ + span - 1);
        int minimumY = plans.isEmpty() ? 0 : worldBottom.getAsInt();
        int[] tops = CaveCeilingMask.waterCaveTops(chunkX, chunkZ, around, runtime::raster);
        return (x, y, z) -> y > tops[(z - originZ) * span + x - originX] || besideHistorical(historical, x, z, chunkX, chunkZ, shell)
                || !plans.isEmpty() && planner.sample(plans, x, y + minimumY, z).owned();
    }

    private static boolean besideHistorical(boolean[] historical, int x, int z, int chunkX, int chunkZ, int shell) {
        for (int dz = -shell; dz <= shell; dz += shell) {
            for (int dx = -shell; dx <= shell; dx += shell) {
                int slotX = ((x + dx) >> 4) - chunkX + 1;
                int slotZ = ((z + dz) >> 4) - chunkZ + 1;
                if (slotX >= 0 && slotX < 3 && slotZ >= 0 && slotZ < 3 && historical[slotZ * 3 + slotX]) {
                    return true;
                }
            }
        }
        return false;
    }

    private void generateFalls(MantleWriter writer, IrisComplex complex, HydrologyRuntime runtime, ChunkWaterRaster own, int chunkX,
                               int chunkZ) {
        if (!holdsWater(own)) {
            return;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        for (int slot = 0; slot < around.length; slot++) {
            int rasterX = chunkX + slot % 3 - 1;
            int rasterZ = chunkZ + slot / 3 - 1;
            around[slot] = slot == 4 ? own : CaveCeilingMask.ready(runtime.raster(rasterX, rasterZ), rasterX, rasterZ);
        }
        int[] heads = new int[GRID * GRID];
        complex.effectiveWaterHeads(chunkX, chunkZ, around, heads);
        Falls falls = plan(chunkX, chunkZ, writer.getMantle().getWorldHeight(), heads);
        if (falls != null) {
            publish(writer, complex, runtime.settings().seams(), around, falls);
        }
    }

    static Falls plan(int chunkX, int chunkZ, int worldHeight, int[] heads) {
        int[] bottom = null;
        int[] top = null;
        int[] source = null;
        for (int lz = 0; lz < CHUNK; lz++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                int cell = (lz + 1) * GRID + lx + 1;
                int head = heads[cell];
                if (head == NO_WATER) {
                    continue;
                }
                int highest = head;
                int from = -1;
                for (int side : SIDES) {
                    if (heads[cell + side] > highest) {
                        highest = heads[cell + side];
                        from = cell + side;
                    }
                }
                if (from < 0) {
                    continue;
                }
                if (head < 0 || highest >= worldHeight) {
                    throw new IllegalStateException("Hydrology fall at " + ((chunkX << 4) + lx) + "," + ((chunkZ << 4) + lz) + " from "
                            + highest + " to " + head + " leaves the world height " + worldHeight + ".");
                }
                if (bottom == null) {
                    bottom = new int[CHUNK * CHUNK];
                    top = new int[CHUNK * CHUNK];
                    source = new int[CHUNK * CHUNK];
                    Arrays.fill(top, NO_WATER);
                }
                bottom[lz << 4 | lx] = head + 1;
                top[lz << 4 | lx] = highest;
                source[lz << 4 | lx] = from;
            }
        }
        return bottom == null ? null : new Falls(chunkX, chunkZ, bottom, top, source);
    }

    private static void publish(MantleWriter writer, IrisComplex complex, Map<String, String> seams, ChunkWaterRaster[] around, Falls falls) {
        SubterrainPlanner planner = complex.getSubterrainPlanner();
        boolean features = planner != null && !planner.isEmpty();
        int minimumY = features ? writer.getEngine().getWorld().minHeight() : 0;
        for (int index = 0; index < CHUNK * CHUNK; index++) {
            if (!falls.falling(index)) {
                continue;
            }
            int x = falls.blockX(index);
            int z = falls.blockZ(index);
            int sourceX = falls.sourceX(index);
            int sourceZ = falls.sourceZ(index);
            ChunkWaterRaster sourceRaster = around[((sourceZ >> 4) - falls.chunkZ() + 1) * 3 + (sourceX >> 4) - falls.chunkX() + 1];
            String profile = FluidSeams.fallingFluid(seams, sourceRaster.fluid(sourceX & 15, sourceZ & 15), around[4].fluid(x & 15, z & 15));
            NativeBlockState falling = fallingFluidState(complex.resolveWaterFluid(profile, sourceX, sourceZ));
            for (int y = falls.bottom()[index]; y <= falls.top()[index]; y++) {
                if (features && planner.sample(x, y + minimumY, z).owned()) {
                    continue;
                }
                writer.setData(x, y, z, falling);
                writer.setData(x, y, z, UpdateMatter.ON);
            }
        }
    }

    private static boolean holdsWater(ChunkWaterRaster raster) {
        if (raster.empty()) {
            return false;
        }
        for (int lz = 0; lz < CHUNK; lz++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                if (raster.waterHead(lx, lz) != Integer.MIN_VALUE) {
                    return true;
                }
            }
        }
        return false;
    }

    static NativeBlockState fallingFluidState(NativeBlockState fluid) {
        return fluidAtLevel(fluid, "8");
    }

    /** The fluid as the game has it at this level, 8 where it falls. A block without levels stays as it is. */
    public static NativeBlockState fluidAtLevel(NativeBlockState fluid, String level) {
        if (!levelled(fluid) || level.equals(IrisProceduralBlocks.propertyValue(fluid, "level"))) {
            return fluid;
        }
        return fluid.withProperty("level", level);
    }

    private static boolean levelled(NativeBlockState fluid) {
        if (IrisProceduralBlocks.hasProperty(fluid, "level")) {
            return true;
        }
        if (fluid.key() == null) {
            return false;
        }
        String material = IrisProceduralBlocks.materialKey(fluid);
        return material.equals("minecraft:water") || material.equals("minecraft:lava");
    }

    record Falls(int chunkX, int chunkZ, int[] bottom, int[] top, int[] source) {
        boolean falling(int index) {
            return top[index] != NO_WATER;
        }

        int blockX(int index) {
            return (chunkX << 4) + (index & 15);
        }

        int blockZ(int index) {
            return (chunkZ << 4) + (index >> 4);
        }

        int sourceX(int index) {
            return (chunkX << 4) - 1 + source[index] % GRID;
        }

        int sourceZ(int index) {
            return (chunkZ << 4) - 1 + source[index] / GRID;
        }
    }
}
