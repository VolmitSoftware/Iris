package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeaturePolicy;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandPolicy;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/** Tells the game's side about the land of other dimensions in a world. */
public final class IrisLandPolicy implements NativeLandPolicy<IrisDimension> {
    // Structures ask only whether a block is solid, so every rock is the same to them.
    private static final String ROCK = "minecraft:stone";
    private static final int CELL = 4;
    private static final int WIDTH = 16;

    private final Supplier<Engine> engine;

    /** @param engine asked anew each time, because a generator can exist before its engine */
    public IrisLandPolicy(Supplier<Engine> engine) {
        this.engine = Objects.requireNonNull(engine);
    }

    @Override
    public IrisDimension dimension() {
        Engine current = engine.get();
        return current.getComplex().getLand() == null ? null : current.getDimension();
    }

    @Override
    public int runtimeId() {
        return engine.get().getCacheID();
    }

    @Override
    public List<Land> lands() {
        return runtime().lands().stream().map(IrisLandPolicy::describe).toList();
    }

    private static Land describe(art.arcane.iris.generation.land.Land land) {
        LandDimension source = land.source();
        return new Land(land.id(), land.dimension(), source.biomes().stream().map(LandBiome::id).toList(),
                source.minY(), source.height(), source.groundMinY(), source.groundHeight(), source.seaLevel(), land.offset());
    }

    @Override
    public int[] lands(int chunkX, int chunkZ) {
        LandPlan plan = runtime().plan();
        LandPlan.Reach reach = plan.reach(chunkX, chunkZ);
        if (reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.BESIDE) {
            return new int[0];
        }
        // One column of each cell is enough, because an owner has whole cells.
        return IntStream.range(0, CELL * CELL)
                .map(cell -> plan.owner(chunkX * WIDTH + cell / CELL * CELL, chunkZ * WIDTH + cell % CELL * CELL))
                .filter(owner -> owner != LandPlan.IRIS).distinct().sorted().toArray();
    }

    @Override
    public int owner(int blockX, int blockZ) {
        return runtime().plan().owner(blockX, blockZ);
    }

    @Override
    public int single(int blockX, int blockZ) {
        return runtime().plan().single(blockX, blockZ);
    }

    @Override
    public boolean isBent(int land, int blockX, int blockZ) {
        LandPlan plan = runtime().plan();
        return plan.owner(blockX, blockZ) != land || plan.shift(blockX, blockZ) != 0;
    }

    @Override
    public int worldY(int blockX, int landY, int blockZ) {
        LandRuntime runtime = runtime();
        int owner = runtime.plan().owner(blockX, blockZ);
        return owner == LandPlan.IRIS ? landY : runtime.move(blockX, blockZ).moved(landY) + runtime.lands().get(owner).offset();
    }

    @Override
    public int landY(int blockX, int worldY, int blockZ) {
        LandRuntime runtime = runtime();
        int owner = runtime.plan().owner(blockX, blockZ);
        return owner == LandPlan.IRIS ? worldY : runtime.move(blockX, blockZ).source(worldY - runtime.lands().get(owner).offset());
    }

    @Override
    public int structureY(int land, int blockX, int landY, int blockZ) {
        Engine current = engine.get();
        LandRuntime runtime = current.getComplex().getLand();
        LandColumn column = column(land, blockX, blockZ);
        boolean isOwner = runtime.plan().owner(blockX, blockZ) == land;
        // What floats stays with its fluid until the ground rises out of it.
        if (column.surface() > column.floor() && landY >= column.surface() - 1) {
            int lifted = isOwner ? runtime.move(blockX, blockZ).surface(column.surface()) - column.surface() : 0;
            return landY + lifted + runtime.lands().get(land).offset();
        }
        return isOwner ? worldY(blockX, landY, blockZ)
                : landY + Engine.hostHeight(current, blockX, blockZ, true) + current.getMinHeight() + 1 - column.floor();
    }

    @Override
    public int baseSurface(int land, int blockX, int blockZ) {
        return column(land, blockX, blockZ).surface();
    }

    @Override
    public int baseFloor(int land, int blockX, int blockZ) {
        return column(land, blockX, blockZ).floor();
    }

    @Override
    public String[] baseColumn(int land, int blockX, int blockZ) {
        LandDimension source = runtime().lands().get(land).source();
        LandColumn column = column(land, blockX, blockZ);
        String[] states = new String[source.height()];
        for (int y = 0; y < states.length; y++) {
            int block = column.block(source.minY() + y);
            states[y] = block == LandColumn.ROCK ? ROCK : source.states().name(block);
        }
        return states;
    }

    private LandColumn column(int land, int blockX, int blockZ) {
        LandRuntime runtime = runtime();
        return runtime.column(runtime.lands().get(land), blockX, blockZ);
    }

    @Override
    public String biome(int land, int blockX, int landY, int blockZ) {
        LandRuntime runtime = runtime();
        art.arcane.iris.generation.land.Land source = runtime.lands().get(land);
        return source.source().biomes().get(runtime.biome(source, blockX, landY, blockZ)).id();
    }

    @Override
    public Set<String> biomes(int land, int chunkX, int chunkZ) {
        LandRuntime runtime = runtime();
        LandBlocks blocks = runtime.chunk(runtime.lands().get(land), chunkX, chunkZ);
        Set<Integer> found = new HashSet<>();
        for (int x = 0; x < CELL; x++) {
            for (int z = 0; z < CELL; z++) {
                for (int y = 0; y < blocks.height() / CELL; y++) {
                    found.add(blocks.biome(x, y, z));
                }
            }
        }
        List<LandBiome> biomes = runtime.lands().get(land).source().biomes();
        Set<String> keys = new HashSet<>();
        for (int biome : found) {
            keys.add(biomes.get(biome).id());
        }
        return keys;
    }

    @Override
    public String[] cells(int land, int chunkX, int chunkZ) {
        LandRuntime runtime = runtime();
        LandBlocks blocks = runtime.chunk(runtime.lands().get(land), chunkX, chunkZ);
        List<LandBiome> biomes = runtime.lands().get(land).source().biomes();
        String[] cells = new String[blocks.height() / CELL * CELL * CELL];
        for (int cell = 0; cell < cells.length; cell++) {
            cells[cell] = biomes.get(blocks.biome(cell % CELL, cell / (CELL * CELL), cell / CELL % CELL)).id();
        }
        return cells;
    }

    @Override
    public NativeImportedFeaturePolicy<IrisDimension> features() {
        return new ImportedFeaturePolicy(engine.get());
    }

    @Override
    public void beards(Beards beards) {
        engine.get().setLandBeards((land, chunkX, chunkZ) -> describe(beards.of(land.id(), chunkX, chunkZ)));
    }

    private static LandBeard describe(Beard beard) {
        return beard == null ? null : new LandBeard(
                beard.pieces().stream().map(piece -> new LandBeard.Piece(piece.minX(), piece.minY(), piece.minZ(), piece.maxX(), piece.maxY(),
                        piece.maxZ(), LandBeard.Adjustment.valueOf(piece.adjustment().toUpperCase(Locale.ROOT)), piece.groundDelta())).toList(),
                beard.junctions().stream().map(junction -> new LandBeard.Junction(junction.x(), junction.groundY(), junction.z())).toList());
    }

    @Override
    public void error(String message, Throwable cause) {
        if (cause == null) {
            IrisLogging.error("Iris " + message);
        } else {
            IrisLogging.reportError("Iris " + message, cause);
        }
    }

    private LandRuntime runtime() {
        return engine.get().getComplex().getLand();
    }
}
