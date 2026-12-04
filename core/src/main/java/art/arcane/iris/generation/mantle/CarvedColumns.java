package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.function.BooleanSupplier;

/**
 * Which blocks of a column are carved, one byte per world-relative Y: natural terrain openings, hydrology cells,
 * subterrain rooms and mantle caverns, decided by {@link CarveOwnership}. A column reads either as the mantle holds it
 * now or as it stood before the object pass journaled its originals.
 */
final class CarvedColumns {
    private static final BooleanSupplier ALWAYS = () -> true;
    private static final BooleanSupplier NEVER = () -> false;

    private final EngineMantle engineMantle;
    private final Mantle<Matter> mantle;
    private final ChunkSource chunks;

    CarvedColumns(EngineMantle engineMantle, Mantle<Matter> mantle, ChunkSource chunks) {
        this.engineMantle = engineMantle;
        this.mantle = mantle;
        this.chunks = chunks;
    }

    byte[] current(int x, int z, int height) {
        int cappedHeight = Math.min(Math.max(height, 0), mantle.getWorldHeight());
        byte[] carvedColumn = new byte[cappedHeight];
        if (cappedHeight <= 0) {
            return carvedColumn;
        }

        Terrain3DColumn transformed = engineMantle.getComplex().transformedColumn(x, z);
        markNaturalOpenings(carvedColumn, transformed, x, z);

        MantleChunk<Matter> chunk = chunks.acquire(x >> 4, z >> 4);
        SubterrainCell[] subterrain = subterrainColumn(x, z, cappedHeight);
        int localX = x & 15;
        int localZ = z & 15;
        MatterSlice<MatterCavern> cavernSlice = null;
        MatterSlice<HydrologyCaveCell> hydrologySlice = null;
        for (int y = 0; y < cappedHeight; y++) {
            int localY = y & 15;
            if (localY == 0) {
                Matter matter = chunk == null || !chunk.exists(y >> 4) ? null : chunk.get(y >> 4);
                cavernSlice = matter == null ? null : matter.getSlice(MatterCavern.class);
                hydrologySlice = matter == null || !matter.hasSlice(HydrologyCaveCell.class)
                        ? null
                        : matter.getSlice(HydrologyCaveCell.class);
            }
            HydrologyCaveCell hydrology = hydrologySlice == null ? null : hydrologySlice.get(localX, localY, localZ);
            boolean cavern = cavernSlice != null && cavernSlice.get(localX, localY, localZ) != null;
            carvedColumn[y] = carvedByte(transformed, y, hydrology, subterrain, carvedColumn[y] != 0, cavern);
        }
        return carvedColumn;
    }

    byte[] beforeObjects(int x, int z, int height) {
        int cappedHeight = Math.min(Math.max(height, 0), mantle.getWorldHeight());
        byte[] carvedColumn = new byte[cappedHeight];
        if (cappedHeight <= 0) {
            return carvedColumn;
        }

        Terrain3DColumn transformed = engineMantle.getComplex().transformedColumn(x, z);
        markNaturalOpenings(carvedColumn, transformed, x, z);

        MantleChunk<Matter> chunk = chunks.acquire(x >> 4, z >> 4);
        SubterrainCell[] subterrain = subterrainColumn(x, z, cappedHeight);
        if (chunk == null) {
            for (int y = 0; y < cappedHeight; y++) {
                carvedColumn[y] = carvedByte(transformed, y, null, subterrain, carvedColumn[y] != 0, false);
            }
            return carvedColumn;
        }

        synchronized (chunk) {
            readJournaledColumn(chunk, carvedColumn, transformed, subterrain, x, z);
        }
        return carvedColumn;
    }

    /** Carved flags from the journaled originals where the object pass captured them, else from the mantle as is. */
    private static void readJournaledColumn(MantleChunk<Matter> chunk, byte[] carvedColumn, Terrain3DColumn transformed,
                                            SubterrainCell[] subterrain, int x, int z) {
        int cappedHeight = carvedColumn.length;
        MatterSlice<PreObjectMatterCell> journalSlice = null;
        MatterSlice<MatterCavern> cavernSlice = null;
        MatterSlice<HydrologyCaveCell> hydrologySlice = null;
        for (int y = 0; y < cappedHeight; y++) {
            int localY = y & 15;
            if (localY == 0) {
                Matter matter = chunk.exists(y >> 4) ? chunk.get(y >> 4) : null;
                journalSlice = matter == null ? null : matter.getSlice(PreObjectMatterCell.class);
                cavernSlice = matter == null ? null : matter.getSlice(MatterCavern.class);
                hydrologySlice = matter == null ? null : matter.getSlice(HydrologyCaveCell.class);
            }
            PreObjectMatterCell cell = journalSlice == null
                    ? null
                    : journalSlice.get(x & 15, localY, z & 15);
            HydrologyCaveCell hydrology = cell != null && cell.hydrologyCaptured()
                    ? cell.hydrology()
                    : hydrologySlice == null
                    ? null
                    : hydrologySlice.get(x & 15, localY, z & 15);
            MatterCavern cavern = cell != null && cell.cavernCaptured()
                    ? cell.cavern()
                    : cavernSlice == null ? null : cavernSlice.get(x & 15, localY, z & 15);
            carvedColumn[y] = carvedByte(transformed, y, hydrology, subterrain, carvedColumn[y] != 0, cavern != null);
        }
    }

    /** Marks the open blocks of the untransformed 3D terrain column that no other dimension layer owns. */
    private void markNaturalOpenings(byte[] carvedColumn, Terrain3DColumn transformed, int x, int z) {
        Terrain3DColumn terrainColumn = transformed == null ? engineMantle.getComplex().terrainColumn(x, z) : null;
        if (terrainColumn == null) {
            return;
        }
        int maximumY = Math.min(carvedColumn.length, terrainColumn.topY());
        for (int y = Math.max(0, terrainColumn.minY()); y < maximumY; y++) {
            if (!terrainColumn.isSolid(y) && !engineMantle.getEngine().isAdditionalTerrainOwned(x, y, z)) {
                carvedColumn[y] = 1;
            }
        }
    }

    private SubterrainCell[] subterrainColumn(int x, int z, int height) {
        Engine engine = engineMantle.getEngine();
        if (engine.subterrainAbsentInChunk(x >> 4, z >> 4)) {
            return null;
        }
        SubterrainCell[] cells = new SubterrainCell[height];
        for (int y = 0; y < height; y++) {
            cells[y] = engine.getSubterrainCell(x, y, z);
        }
        return cells;
    }

    private static byte carvedByte(Terrain3DColumn transformed, int y, HydrologyCaveCell hydrology, SubterrainCell[] subterrain,
                                   boolean naturalOpening, boolean cavern) {
        return CarveOwnership.carved(transformed, y, hydrology, subterrain == null ? null : subterrain[y],
                naturalOpening ? ALWAYS : NEVER, cavern ? ALWAYS : NEVER) ? (byte) 1 : 0;
    }

    @FunctionalInterface
    interface ChunkSource {
        MantleChunk<Matter> acquire(int chunkX, int chunkZ);
    }
}
