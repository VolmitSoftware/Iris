package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

/** Writes the land columns of a chunk over whatever Iris put there. */
public final class LandPainter implements LandMover.Target {
    private static final String BEDROCK = "minecraft:bedrock";
    private static final int WIDTH = 16;
    private static final int CELL = 4;

    private final Engine engine;
    private final LandRuntime runtime;
    private final LandColumns columns;
    private final Land land;
    private final LandPalette palette;
    private final LandBlocks source;
    private final Hunk<NativeBlockState> blocks;
    private final int bottom;
    // Null for the columns of others.
    private final LandRock[] rocks = new LandRock[WIDTH * WIDTH];

    private LandPainter(Engine engine, LandRuntime runtime, LandColumns columns, Land land, LandBlocks source, Hunk<NativeBlockState> blocks) {
        this.engine = engine;
        this.runtime = runtime;
        this.columns = columns;
        this.land = land;
        this.source = source;
        this.blocks = blocks;
        palette = runtime.palette(land);
        bottom = engine.getMinHeight();
    }

    /** @param chunkX the chunk, which holds at least one column of a land */
    public static void paint(Engine engine, int chunkX, int chunkZ, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes) {
        LandRuntime runtime = engine.getComplex().getLand();
        LandColumns columns = runtime.columns(chunkX, chunkZ);
        if (runtime.plan().reach(chunkX, chunkZ) == LandPlan.Reach.MIXED) {
            clear(columns, blocks);
        }
        for (Land land : runtime.lands()) {
            if (owns(columns, land)) {
                LandPainter painter = new LandPainter(engine, runtime, columns, land, runtime.chunk(land, chunkX, chunkZ), blocks);
                painter.paint();
                painter.paintBiomes(biomes);
            }
        }
    }

    private static boolean owns(LandColumns columns, Land land) {
        for (int column = 0; column < WIDTH * WIDTH; column++) {
            if (columns.owner(column / WIDTH, column % WIDTH) == land.id()) {
                return true;
            }
        }
        return false;
    }

    private static void clear(LandColumns columns, Hunk<NativeBlockState> blocks) {
        NativeBlockState air = IrisPlatforms.get().registries().air();
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                for (int y = columns.owner(x, z) == LandPlan.IRIS ? blocks.getHeight() : 0; y < blocks.getHeight(); y++) {
                    NativeBlockState state = blocks.getRaw(x, y, z);
                    if (state != null && !state.isAir()) {
                        blocks.setRaw(x, y, z, air);
                    }
                }
            }
        }
    }

    private void paint() {
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                if (columns.owner(x, z) == land.id()) {
                    rocks[x * WIDTH + z] = LandRock.of(source, land.source().states(), x, z);
                }
            }
        }
        LandMover.write(source, land.source().states(), runtime.plan()::shift, land.offset(), this);
        int landBottom = Math.min(source.minY() + land.offset() - bottom, blocks.getHeight());
        NativeBlockState worldBedrock = engine.getDimension().isBedrock() ? IrisPlatforms.get().registries().block(BEDROCK) : null;
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                LandRock rock = rocks[x * WIDTH + z];
                if (rock == null || rock.block() == BlockStates.AIR) {
                    continue;
                }
                for (int y = 0; y < landBottom; y++) {
                    blocks.setRaw(x, y, z, palette.state(rock.block()));
                }
                if (worldBedrock != null) {
                    blocks.setRaw(x, 0, z, worldBedrock);
                }
            }
        }
    }

    @Override
    public void block(int x, int worldY, int z, int block) {
        int y = worldY - bottom;
        LandRock rock = rocks[x * WIDTH + z];
        if (rock != null && y >= 0 && y < blocks.getHeight()) {
            blocks.setRaw(x, y, z, palette.state(rock.shown(worldY - land.offset(), block)));
        }
    }

    @Override
    public void update(int x, int worldY, int z) {
        int y = worldY - bottom;
        IrisComplex complex = engine.getComplex();
        if (y >= 0 && y < blocks.getHeight() && columns.owner(x, z) == land.id() && complex.allowsMantleChunkWrite(source.x(), source.z())) {
            engine.getMantle().updateBlock(source.x() * WIDTH + x, y, source.z() * WIDTH + z);
        }
    }

    private void paintBiomes(Hunk<NativeBiome> biomes) {
        for (int cellX = 0; cellX < CELL; cellX++) {
            for (int cellZ = 0; cellZ < CELL; cellZ++) {
                if (columns.owner(cellX * CELL, cellZ * CELL) != land.id()) {
                    continue;
                }
                ColumnMove move = LandMover.move(source, runtime.plan()::shift, LandCells.middle(cellX * CELL), LandCells.middle(cellZ * CELL));
                int from = 0;
                int biome = LandCells.biome(source, move, land.offset(), cellX, bottom, cellZ);
                for (int y = CELL; y <= biomes.getHeight(); y += CELL) {
                    int next = y == biomes.getHeight() ? -1 : LandCells.biome(source, move, land.offset(), cellX, bottom + y, cellZ);
                    if (next != biome) {
                        biomes.set(cellX * CELL, from, cellZ * CELL, cellX * CELL + CELL - 1, y - 1, cellZ * CELL + CELL - 1, palette.biome(biome));
                        from = y;
                        biome = next;
                    }
                }
            }
        }
    }
}
