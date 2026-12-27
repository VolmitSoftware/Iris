package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.HeightBand;
import art.arcane.iris.generation.terrain.IrisDimension;

import java.util.Objects;

public final class SubterrainChunkCells {
    private final Engine engine;
    private final boolean delegated;
    private final SubterrainPlanner.ChunkSampler sampler;
    private final int minimumY;
    private RoomBiome lastBiome;

    private SubterrainChunkCells(Engine engine, boolean delegated, SubterrainPlanner.ChunkSampler sampler, int minimumY) {
        this.engine = Objects.requireNonNull(engine);
        this.delegated = delegated;
        this.sampler = sampler;
        this.minimumY = minimumY;
    }

    public static SubterrainChunkCells of(Engine engine, int chunkX, int chunkZ) {
        return engine instanceof IrisEngine irisEngine
                ? irisEngine.subterrainChunkCells(chunkX, chunkZ)
                : delegated(engine);
    }

    public static SubterrainChunkCells delegated(Engine engine) {
        return new SubterrainChunkCells(engine, true, null, 0);
    }

    static SubterrainChunkCells planned(Engine engine, SubterrainPlanner planner, int chunkX, int chunkZ, int minimumY) {
        return new SubterrainChunkCells(engine, false, planner == null ? null : planner.chunkSampler(chunkX, chunkZ), minimumY);
    }

    static SubterrainPlanner activePlanner(IrisComplex complex, IrisDimension dimension) {
        if (complex == null || dimension == null || !admits(dimension)) {
            return null;
        }
        return complex.getSubterrainPlanner();
    }

    static boolean admits(IrisDimension dimension) {
        return dimension.allowsSubterrainFeatures()
                && dimension.getSubterrainFeatures() != null && !dimension.getSubterrainFeatures().isEmpty();
    }

    /** The heights of a column of this chunk that a room can take up. */
    HeightBand rooms(int x, int z) {
        HeightBand band = new HeightBand();
        if (!delegated) {
            int lowest = sampler == null ? Integer.MAX_VALUE : sampler.minY(x & 15, z & 15);
            int highest = sampler == null ? Integer.MIN_VALUE : sampler.maxY(x & 15, z & 15);
            band.narrow(lowest <= highest ? lowest - minimumY : 1, lowest <= highest ? highest - minimumY : 0);
        }
        return band;
    }

    public SubterrainCell cell(int x, int y, int z) {
        if (delegated) {
            SubterrainCell cell = engine.getSubterrainCell(x, y, z);
            return cell == null ? SubterrainCell.OUTSIDE : cell;
        }
        return sampler == null ? SubterrainCell.OUTSIDE : sampler.sample(x, y + minimumY, z);
    }

    public IrisBiome biome(int x, int y, int z) {
        if (delegated) {
            return engine.getSubterrainBiome(x, y, z);
        }
        SubterrainCell cell = cell(x, y, z);
        if (!cell.occupied() || cell.room().biome().isEmpty()) {
            return null;
        }
        String key = cell.room().biome();
        RoomBiome known = lastBiome;
        if (known == null || !known.key().equals(key)) {
            known = new RoomBiome(key, engine.getSubterrainBiome(x, y, z));
            lastBiome = known;
        }
        return known.biome();
    }

    private record RoomBiome(String key, IrisBiome biome) {
    }
}
