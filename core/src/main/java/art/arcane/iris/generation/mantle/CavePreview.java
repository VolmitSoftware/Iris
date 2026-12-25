package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** A bounded carving pass into unpublished chunks. Coordinates exposed to Studio are absolute block coordinates. */
public final class CavePreview {
    public static final int SIZE = 64;
    public static final String COMBINED = "Combined carving";
    public enum Cell {
        ROCK, OPEN, PILLAR, WATER, LAVA, PALETTE, REJECTED;

        /** What a carved block shows once {@code terrain} has settled its pool. */
        static Cell of(MatterCavern cavern, int x, int y, int z, NamedCaveFluid.Terrain terrain) {
            boolean pool = NamedCaveFluid.requiresSupport(cavern);
            return switch ((pool ? NamedCaveFluid.resolve(cavern, x, y, z, terrain) : cavern).getLiquid()) {
                case 1 -> PALETTE;
                case 2 -> LAVA;
                case NamedCaveFluid.WATER -> WATER;
                default -> pool ? REJECTED : OPEN;
            };
        }
    }
    private static final MatterCavern OUTSIDE = new MatterCavern(true, "", (byte) 3);
    private final Cell[] cells = new Cell[SIZE * SIZE * SIZE];
    private final String[] biomes = new String[cells.length];
    private final float[] density;
    private final int x0, z0, y0;
    private final int height;
    private final int bottom;
    private final long seed;

    private CavePreview(Engine engine, int x, int y, int z, boolean noise, long seed) {
        bottom = engine.getWorld().minHeight();
        height = engine.getHeight();
        x0 = x - SIZE / 2;
        z0 = z - SIZE / 2;
        y0 = Math.clamp(y - SIZE / 2, bottom, Math.max(bottom, bottom + height - SIZE));
        this.seed = seed;
        density = noise ? new float[cells.length] : null;
        Arrays.fill(cells, Cell.ROCK);
    }

    public int x0() { return x0; }
    public int y0() { return y0; }
    public int z0() { return z0; }
    public long seed() { return seed; }
    public boolean hasDensity() { return density != null; }
    public Cell cell(int x, int y, int z) { return cells[index(x,y,z)]; }

    public String biome(int x, int y, int z) { return biomes[index(x,y,z)]; }
    public float density(int x, int y, int z) { return density[index(x,y,z)]; }
    private static int index(int x, int y, int z) { return (y * SIZE + z) * SIZE + x; }

    public static CavePreview sample(Engine engine, int x, int y, int z, String key, long offset) throws Exception {
        try (var lease = engine.acquireGenerationLease("studio_cave_preview")) {
            var data = engine.getData();
            IrisCave cave = key.startsWith("caves/") ? data.getCaveLoader().load(key.substring(6)) : null;
            IrisCaveProfile profile = switch (key.split("/", 2)[0]) {
                case "biomes" -> data.getBiomeLoader().load(key.substring(7)).getCaveProfile();
                case "regions" -> data.getRegionLoader().load(key.substring(8)).getCaveProfile();
                case "dimensions" -> engine.getDimension().getCaveProfile();
                default -> cave == null ? null : cave.noise();
            };
            CaveWorld world = CaveWorld.of(engine);
            CaveDesign design = key.equals(COMBINED) ? null
                    : cave != null && cave.shaped() ? CaveDesign.of(world, cave, offset) : CaveDesign.of(world, profile);
            var preview = new CavePreview(engine, x, y, z, design != null && design.hasDensity(), design == null ? world.seed() : design.seed());
            preview.generate(engine, lease.sessionId(), design);
            return preview;
        }
    }

    private void generate(Engine engine, long session, CaveDesign design) {
        var em = engine.getMantle();
        var adapter = IrisEngineMantle.createRuntimeDataAdapter(engine.getData());
        var layer = new MantleCarvingComponent(em, false);
        int low = y0 - bottom;
        double[] weights = new double[256];
        Arrays.fill(weights, 1D);
        // A shape is worked out block by block, so it is only carved where it shows.
        HeightBand band = design == null || design.hasDensity() ? HeightBand.UNLIMITED
                : new HeightBand(Math.max(0, low - 1), Math.min(low + SIZE - 1, height - 1));
        // Include the floor and one layer around the sample for the pocket support check.
        int stride = SIZE + 2;
        MatterCavern[] sample = new MatterCavern[stride * stride * (SIZE + 1)];
        boolean sweeps = !engine.getDimension().getDisabledComponents().contains(ReservedFlag.LOOSE_ROCK);
        // Loose rock is found with the chunks around each one.
        int border = sweeps ? 1 : 0;
        int firstX = (x0 - 1) >> 4, lastX = (x0 + SIZE) >> 4, firstZ = (z0 - 1) >> 4, lastZ = (z0 + SIZE) >> 4;
        boolean flooded = design == null && MantleHydrologyComponent.isEnabledFor(engine.getDimension());
        Map<Position2, MantleChunk<Matter>> carved = new HashMap<>();
        for (int cx = firstX - border; cx <= lastX + border; cx++) {
            for (int cz = firstZ - border; cz <= lastZ + border; cz++) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                int ox = cx << 4, oz = cz << 4;
                var context = new ChunkContext(ox, oz, engine.getComplex(), session, false, ChunkContext.PrefillPlan.NONE, null);
                var chunk = new MantleChunk<Matter>((height + 15) >> 4, cx, cz, adapter, MantleHooks.NONE);
                carved.put(new Position2(cx, cz), chunk);
                try (var scope = IrisContext.open(engine, session, context);
                     var writer = MantleWriter.around(em, em.getMantle(), chunk, cx, cz, 0)) {
                    if (design != null) {
                        var surface = MantleCarvingComponent.prepareChunkSurfaceHeights(cx, cz, context, new int[256], new double[256]);
                        var pillars = new StandingPillars(height);
                        design.carve(new MantleCaveCellSink(chunk, height), cx, cz, weights, surface, band, pillars);
                        String skin = design.pillarBiome();
                        pillars.forEach((dx, cy, dz) -> {
                            int x = ox + dx - x0, y = cy - low, z = oz + dz - z0;
                            if (!inside(x, z) || y < 0) return;
                            cells[index(x, y, z)] = Cell.PILLAR;
                            biomes[index(x, y, z)] = skin;
                        });
                    } else if (engine.getDimension().isCarvingEnabled()
                            && !engine.getDimension().getDisabledComponents().contains(ReservedFlag.CARVED)) {
                        layer.generateLayer(writer, cx, cz, context);
                    }
                }
            }
        }
        for (int cx = firstX; cx <= lastX; cx++) {
            for (int cz = firstZ; cz <= lastZ; cz++) {
                int ox = cx << 4, oz = cz << 4;
                var context = new ChunkContext(ox, oz, engine.getComplex(), session, false, ChunkContext.PrefillPlan.NONE, null);
                try (var scope = IrisContext.open(engine, session, context)) {
                    if (sweeps) {
                        // A single design is carved as if there were no water caves.
                        List<WaterCave> waterCaves = design != null ? List.of()
                                : engine.getComplex().getHydrologyRuntime().waterCaves(cx, cz, MantleLooseRockComponent.WATER_CAVE_REACH);
                        MantleLooseRockComponent.open((x, z) -> carved.get(new Position2(x, z)), bottom, height, engine.getComplex(), waterCaves, cx, cz);
                    }
                    if (flooded && engine.getComplex().allowsMantleChunkWrite(cx, cz)) {
                        try (var writer = MantleWriter.around(em, em.getMantle(), carved.get(new Position2(cx, cz)), cx, cz, 0)) {
                            MantleHydrologyComponent.writeWaterCaves(writer, engine.getComplex(), engine.getComplex().getHydrologyRuntime(), cx, cz);
                        }
                    }
                    copy(engine, sample, stride, ox, oz, low, carved.get(new Position2(cx, cz)), density == null ? null : design);
                }
            }
        }
        NamedCaveFluid.Terrain terrain = (x,y,z) -> x < -1 || x > SIZE || z < -1 || z > SIZE || y < -1
                ? OUTSIDE : sample[((y+1)*stride+z+1)*stride+x+1];
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) {
            var cell = sample[((y+1)*stride+z+1)*stride+x+1];
            if (cell == null || !cell.isCavern()) continue;
            cells[index(x,y,z)] = Cell.of(cell, x, low+y, z, (a,b,c) -> terrain.at(a,b-low,c));
        }
        if (flooded) {
            carved.forEach((at, chunk) -> fillWaterCaves(engine.getComplex(), chunk, at.getX() << 4, at.getZ() << 4, low));
        }
    }

    /** Standing water names the fluid of its river, and falling water is a block in an open cell. */
    private void fillWaterCaves(IrisComplex complex, MantleChunk<Matter> chunk, int ox, int oz, int low) {
        for (int x = Math.max(0, ox - x0); x <= Math.min(SIZE - 1, ox - x0 + 15); x++) {
            for (int z = Math.max(0, oz - z0); z <= Math.min(SIZE - 1, oz - z0 + 15); z++) {
                int wx = x0 + x, wz = z0 + z;
                for (int y = 0; y < SIZE && low + y < height; y++) {
                    HydrologyCaveCell cave = TerrainMatterView.get(chunk, wx, low + y, wz, HydrologyCaveCell.class);
                    if (cave == null || !cave.carves()) continue;
                    NativeBlockState fluid = cave.isWet() ? complex.resolveWaterFluid(cave.fluidProfileKey(), wx, wz)
                            : TerrainMatterView.get(chunk, wx, low + y, wz, NativeBlockState.class);
                    if (fluid == null) continue;
                    cells[index(x, y, z)] = switch (IrisProceduralBlocks.materialKey(fluid)) {
                        case "minecraft:water" -> Cell.WATER;
                        case "minecraft:lava" -> Cell.LAVA;
                        default -> Cell.PALETTE;
                    };
                }
            }
        }
    }

    private static boolean inside(int x, int z) { return x >= 0 && x < SIZE && z >= 0 && z < SIZE; }

    private void copy(Engine engine, MatterCavern[] sample, int stride, int ox, int oz, int low,
                      MantleChunk<Matter> chunk, CaveDesign noise) {
        var scratch = noise == null ? null : CaveCarveScratch.borrow();
        try {
            for (int x = Math.max(-1, ox-x0); x <= Math.min(SIZE, ox-x0+15); x++) {
                for (int z = Math.max(-1, oz-z0); z <= Math.min(SIZE, oz-z0+15); z++) {
                    int wx = x0+x, wz = z0+z;
                    for (int y = Math.max(-low,-1); y < SIZE && low+y < height; y++) {
                        var cell = TerrainMatterView.getComposedCavern(chunk, wx, low+y, wz);
                        sample[((y+1)*stride+z+1)*stride+x+1] = cell;
                        if (!inside(x,z) || y < 0) continue;
                        int i = index(x,y,z);
                        if (noise != null) density[i] = (float) noise.density(scratch, wx, low+y, wz);
                        if (cell == null || !cell.isCavern()) continue;
                        String biome = cell.getCustomBiome();
                        if (biome == null || biome.isBlank()) {
                            var selected = engine.getCaveBiome(wx, low+y, wz);
                            biome = selected == null ? "" : selected.getLoadKey();
                        }
                        biomes[i] = biome;
                    }
                }
            }
        } finally {
            if (scratch != null) scratch.release();
        }
    }
}
