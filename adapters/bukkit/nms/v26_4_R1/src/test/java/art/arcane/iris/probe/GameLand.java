package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.land.LandColumns;
import art.arcane.iris.generation.land.LandPalette;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One dimension of the game as land everywhere west of a block X, made by the interpreter. */
final class GameLand implements LandRuntime, LandPlan {
    private final Land land;
    private final int borderX;
    private final LandBend bend;
    private final ThreadLocal<LandGenerator> generators;
    private final Map<Long, LandBlocks> chunks = new ConcurrentHashMap<>();
    private volatile Beards beards;

    GameLand(String dimension, LandDimension source, int offset, int borderX, LandBend bend) {
        this.land = new Land(0, dimension, source, offset);
        this.borderX = borderX;
        this.bend = bend;
        this.generators = ThreadLocal.withInitial(source::generator);
    }

    LandBeard beard(int chunkX, int chunkZ) {
        return beards.of(land, chunkX, chunkZ);
    }

    @Override
    public List<Land> lands() {
        return List.of(land);
    }

    @Override
    public LandPlan plan() {
        return this;
    }

    @Override
    public LandBiomes biomes() {
        throw new UnsupportedOperationException();
    }

    @Override
    public LandColumns columns(int chunkX, int chunkZ) {
        throw new UnsupportedOperationException();
    }

    @Override
    public LandBlocks chunk(Land land, int chunkX, int chunkZ) {
        return chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL,
                key -> generators.get().chunk(chunkX, chunkZ, beard(chunkX, chunkZ)).pack());
    }

    @Override
    public LandColumn column(Land land, int blockX, int blockZ) {
        return generators.get().column(blockX, blockZ);
    }

    @Override
    public int biome(Land land, int blockX, int landY, int blockZ) {
        return generators.get().biome(blockX, landY, blockZ);
    }

    @Override
    public ColumnMove move(int blockX, int blockZ) {
        return new ColumnMove(land.source().minY(), column(land, blockX, blockZ).floor(), shift(blockX, blockZ));
    }

    @Override
    public LandPalette palette(Land land) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void beards(Beards beards) {
        this.beards = beards;
    }

    @Override
    public void close() {
    }

    @Override
    public int border() {
        return 0;
    }

    @Override
    public Reach reach(int chunkX, int chunkZ) {
        return chunkX * 16 + 15 < borderX ? Reach.LAND : chunkX * 16 < borderX ? Reach.MIXED : Reach.IRIS;
    }

    @Override
    public int owner(int blockX, int blockZ) {
        return blockX < borderX ? land.id() : IRIS;
    }

    @Override
    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        return minX < borderX;
    }

    @Override
    public int distance(int blockX, int blockZ) {
        return blockX < borderX ? borderX - blockX : blockX - borderX + 1;
    }

    @Override
    public int shift(int blockX, int blockZ) {
        return owner(blockX, blockZ) == IRIS ? 0 : bend.shift(blockX, blockZ);
    }

    @Override
    public double irisHeight(int blockX, int blockZ, double natural) {
        return natural;
    }

    @Override
    public double waterWeight(int blockX, int blockZ) {
        return 0D;
    }
}
