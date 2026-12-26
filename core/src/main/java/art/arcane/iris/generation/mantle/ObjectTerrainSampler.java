package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Answers which block terrain generation will put at a position, before the terrain stage has run.
 * Each lookup paints the one column it needs, so a placement never pays for a chunk of terrain.
 */
public final class ObjectTerrainSampler {
    private final Engine engine;
    private final int height;
    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();
    private RNG carve;
    private LandGround land;

    public ObjectTerrainSampler(Engine engine) {
        this.engine = engine;
        this.height = engine.getHeight();
    }

    /**
     * @param openAbove the cell above is carved, so this block is a cave floor
     * @param openBelow the cell below is carved, so this block is a cave ceiling
     */
    public synchronized NativeBlockState block(int x, int y, int z, boolean openAbove, boolean openBelow) {
        if (y < 0 || y >= height) {
            return null;
        }
        IrisComplex complex = engine.getComplex();
        if (isLand(complex, x, z)) {
            return land.block(x, y, z);
        }
        TerrainTransformRuntime transform = complex.getTerrainTransform();
        NativeBlockState natural = transform == null ? column(x, z, y) : transform.block(x, y, z);
        if (natural == null || !natural.isSolid() || natural.isOre() || (!openAbove && !openBelow)) {
            return natural;
        }
        NativeBlockState lining = openAbove ? caveFloor(complex, x, y, z) : caveCeiling(complex, x, y, z);
        return lining == null ? natural : lining;
    }

    /** Whether a datapack's land has a cave here. Iris' own caves are carved in the mantle. */
    synchronized boolean isLandCave(int x, int y, int z) {
        return y >= 0 && y < height && isLand(engine.getComplex(), x, z) && land.isHollow(x, y, z);
    }

    private boolean isLand(IrisComplex complex, int x, int z) {
        LandRuntime runtime = complex.getLand();
        if (runtime == null) {
            return false;
        }
        if (land == null) {
            land = new LandGround(runtime, engine.getMinHeight());
        }
        return land.isLand(x, z);
    }

    private NativeBlockState column(int x, int z, int y) {
        long key = (((long) x) << 32) | (z & 0xFFFFFFFFL);
        Column column = columns.get(key);
        if (column == null || y < column.floor) {
            Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(1, height, 1);
            engine.getMode().paintTerrainColumn(x, z, y, blocks);
            column = new Column(blocks, y);
            columns.put(key, column);
        }
        return column.blocks.getRaw(0, y, 0);
    }

    private NativeBlockState caveFloor(IrisComplex complex, int x, int y, int z) {
        IrisBiome biome = engine.getCaveBiomeBelowSurface(x, y + 1, z);
        if (biome == null) {
            return null;
        }
        KList<NativeBlockState> layers = biome.generateLayers(engine.getDimension(), x, z, carve(), 3, y + 1,
                PackRuntime.of(engine, engine.getData()), complex);
        return layers.hasIndex(0) ? layers.get(0) : null;
    }

    private NativeBlockState caveCeiling(IrisComplex complex, int x, int y, int z) {
        IrisBiome biome = engine.getCaveBiomeBelowSurface(x, y - 1, z);
        if (biome == null) {
            return null;
        }
        KList<NativeBlockState> layers = biome.generateCeilingLayers(engine.getDimension(), x, z, carve(), 3, y - 1,
                PackRuntime.of(engine, engine.getData()), complex);
        return layers.hasIndex(0) ? layers.get(0) : null;
    }

    private RNG carve() {
        if (carve == null) {
            carve = new RNG(engine.getSeedManager().getCarve());
        }
        return carve;
    }

    private record Column(Hunk<NativeBlockState> blocks, int floor) {
    }
}
