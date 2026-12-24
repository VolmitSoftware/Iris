package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CavePillars;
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
    public enum Cell { ROCK, OPEN, PILLAR, WATER, LAVA, PALETTE, REJECTED }
    private static final MatterCavern OUTSIDE = new MatterCavern(true, "", (byte) 3);
    private final Cell[] cells = new Cell[SIZE * SIZE * SIZE];
    private final String[] biomes = new String[cells.length];
    public enum Comparison { UNAVAILABLE, SAME, PREVIEW_ONLY, LOADED_ONLY }
    private final byte[] loaded = new byte[cells.length];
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
    public Comparison comparison(int x, int y, int z) {
        byte recorded = loaded[index(x,y,z)];
        if (recorded == 0) return Comparison.UNAVAILABLE;
        boolean preview = cell(x,y,z) != Cell.ROCK && cell(x,y,z) != Cell.PILLAR;
        if (preview == (recorded == 2)) return Comparison.SAME;
        return preview ? Comparison.PREVIEW_ONLY : Comparison.LOADED_ONLY;
    }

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
            if (!key.equals(COMBINED) && profile == null && (cave == null || !cave.shaped())) {
                throw new IllegalArgumentException("Cave design is unavailable");
            }
            if (profile != null && !profile.isEnabled()) throw new IllegalArgumentException("This profile is disabled");
            long root = engine.getSeedManager().getCarve();
            long seed = cave != null && cave.shaped() ? cave.generationSeed(root) + offset : root;
            var preview = new CavePreview(engine, x, y, z, profile != null, seed);
            preview.generate(engine, lease.sessionId(), cave, profile);
            return preview;
        }
    }

    private void generate(Engine engine, long session, IrisCave cave, IrisCaveProfile profile) {
        var em = engine.getMantle();
        var adapter = IrisEngineMantle.createRuntimeDataAdapter(engine.getData());
        var layer = new MantleCarvingComponent(em, false);
        var noise = profile == null ? null : new IrisCaveCarver3D(engine, profile, new CaveDensityGrid(height), false);
        boolean shape = cave != null && cave.shaped();
        var shapes = shape ? new NamedCaveCarving(engine) : null;
        int low = y0 - bottom;
        var band = new HeightBand(low, Math.min(low + SIZE - 1, height - 1));
        // Include the floor and one layer around the sample for the pocket support check.
        int stride = SIZE + 2;
        MatterCavern[] sample = new MatterCavern[stride * stride * (SIZE + 1)];
        boolean sweeps = !engine.getDimension().getDisabledComponents().contains(ReservedFlag.LOOSE_ROCK);
        // Loose rock is found with the chunks around each one.
        int border = sweeps ? 1 : 0;
        int firstX = (x0 - 1) >> 4, lastX = (x0 + SIZE) >> 4, firstZ = (z0 - 1) >> 4, lastZ = (z0 + SIZE) >> 4;
        boolean flooded = !shape && noise == null && MantleHydrologyComponent.isEnabledFor(engine.getDimension());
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
                    if (shape) {
                        var surface = MantleCarvingComponent.prepareChunkSurfaceHeights(cx, cz, context, new int[256], new double[256]);
                        var pillars = new StandingPillars(height);
                        shapes.preview(cave, seed, ox, oz, surface, new HeightBand(Math.max(0, low - 1), band.highestY()),
                                new MantleCaveCellSink(chunk, height), pillars);
                        String skin = pillarBiome(cave);
                        pillars.forEach((dx, cy, dz) -> {
                            int x = ox + dx - x0, y = cy - low, z = oz + dz - z0;
                            if (!inside(x, z) || y < 0) return;
                            cells[index(x, y, z)] = Cell.PILLAR;
                            biomes[index(x, y, z)] = skin;
                        });
                    } else if (noise != null) {
                        noise.carve(writer, cx, cz);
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
                        List<WaterCave> waterCaves = shape || noise != null ? List.of()
                                : engine.getComplex().getHydrologyRuntime().waterCaves(cx, cz, MantleLooseRockComponent.WATER_CAVE_REACH);
                        MantleLooseRockComponent.open((x, z) -> carved.get(new Position2(x, z)), bottom, height, engine.getComplex(), waterCaves, cx, cz);
                    }
                    if (flooded && engine.getComplex().allowsMantleChunkWrite(cx, cz)) {
                        try (var writer = MantleWriter.around(em, em.getMantle(), carved.get(new Position2(cx, cz)), cx, cz, 0)) {
                            MantleHydrologyComponent.writeWaterCaves(writer, engine.getComplex(), engine.getComplex().getHydrologyRuntime(), cx, cz);
                        }
                    }
                    copy(engine, sample, stride, ox, oz, low, carved.get(new Position2(cx, cz)), noise);
                }
            }
        }
        NamedCaveFluid.Terrain terrain = (x,y,z) -> x < -1 || x > SIZE || z < -1 || z > SIZE || y < -1
                ? OUTSIDE : sample[((y+1)*stride+z+1)*stride+x+1];
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) {
            var cell = sample[((y+1)*stride+z+1)*stride+x+1];
            if (cell == null || !cell.isCavern()) continue;
            boolean pool = NamedCaveFluid.requiresSupport(cell);
            if (pool) cell = NamedCaveFluid.resolve(cell, x, low+y, z, (a,b,c) -> terrain.at(a,b-low,c));
            cells[index(x,y,z)] = switch (cell.getLiquid()) {
                case 1 -> Cell.PALETTE;
                case 2 -> Cell.LAVA;
                case NamedCaveFluid.WATER -> Cell.WATER;
                default -> pool ? Cell.REJECTED : Cell.OPEN;
            };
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

    private static String pillarBiome(IrisCave cave) {
        return cave.cavern().flatMap(CaveCavern::pillars)
                .filter(pillars -> !pillars.forms().isEmpty() && !pillars.biome().isBlank())
                .map(CavePillars::biome).orElse(null);
    }

    private static boolean inside(int x, int z) { return x >= 0 && x < SIZE && z >= 0 && z < SIZE; }

    private void copy(Engine engine, MatterCavern[] sample, int stride, int ox, int oz, int low,
                      MantleChunk<Matter> chunk, IrisCaveCarver3D noise) {
        var plate = engine.getMantle().getMantle().getLoadedRegion(ox >> 9, oz >> 9);
        var recorded = plate == null || plate.isClosed() ? null : plate.get((ox >> 4) & 31, (oz >> 4) & 31);
        if (recorded != null && !recorded.isFlagged(ReservedFlag.CARVED)) recorded = null;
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
                        if (recorded != null) {
                            var prior = TerrainMatterView.getComposedCavern(recorded, wx, low+y, wz);
                            loaded[i] = prior != null && prior.isCavern() ? (byte) 2 : 1;
                        }
                        if (noise != null) density[i] = (float) noise.sampleDensityOptimized(scratch, wx, low+y, wz);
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
