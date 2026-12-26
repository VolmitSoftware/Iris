package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBlockBiomes;
import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.datapack.terrain.PackedLand;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Compares the land that the interpreter and the game make of the same dimension, block for block. */
final class LandComparison {
    private static final int WIDTH = 16;
    private static final int EXAMPLES = 5;

    private final LandGameTerrain game;
    private final LandDimension dimension;
    private final LandGenerator generator;
    private final LandBlockBiomes blockBiomes;
    private final BlockState[] states;
    private final Holder<?>[] biomes;
    private final Map<String, Long> placed = new TreeMap<>();
    private final StringBuilder examples = new StringBuilder();
    private int exampleCount;
    long blocks;
    long wrongBlocks;
    long biomeCells;
    long wrongBiomeCells;
    long wrongBlockBiomes;
    long columns;
    long wrongHeights;
    long wrongUpdates;
    long wrongPacked;
    long packedBytes;
    long shapedBlocks;

    LandComparison(LandGame packs, String dimensionId, String preset, long seed) {
        game = new LandGameTerrain(packs.registries(), LandGameTerrain.stem(packs.registries(), dimensionId, preset), seed);
        dimension = LandDimension.load(packs.files(), dimensionId, preset, seed);
        generator = dimension.generator();
        blockBiomes = new LandBlockBiomes(dimension);
        states = new BlockState[dimension.states().size()];
        for (int i = 0; i < states.length; i++) {
            states[i] = state(dimension.states().name(i));
        }
        biomes = dimension.biomes().stream().map(biome -> packs.registries().lookupOrThrow(Registries.BIOME)
                .getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.parse(biome.id())))).toArray(Holder<?>[]::new);
    }

    private static BlockState state(String name) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState();
        } catch (CommandSyntaxException unknown) {
            throw new IllegalArgumentException("The game has no block " + name, unknown);
        }
    }

    void compare(int chunkX, int chunkZ) {
        compare(game.chunk(chunkX, chunkZ), generator.chunk(chunkX, chunkZ));
    }

    /** Compares a chunk with structures around it. */
    void compare(int chunkX, int chunkZ, LandBeard beard) {
        int[] bare = generator.chunk(chunkX, chunkZ).blocks().clone();
        LandChunk actual = generator.chunk(chunkX, chunkZ, beard);
        for (int i = 0; i < bare.length; i++) {
            shapedBlocks += bare[i] == actual.blocks()[i] ? 0L : 1L;
        }
        compare(game.chunk(chunkX, chunkZ, structures(chunkX * WIDTH, chunkZ * WIDTH, beard)), actual);
    }

    /** As the game collects them from the structures that it knows. */
    private static Beardifier structures(int minX, int minZ, LandBeard beard) {
        List<Beardifier.Rigid> pieces = beard.pieces().stream().map(piece -> new Beardifier.Rigid(
                new BoundingBox(piece.minX(), piece.minY(), piece.minZ(), piece.maxX(), piece.maxY(), piece.maxZ()),
                TerrainAdjustment.valueOf(piece.adjustment().name()), piece.groundDelta())).toList();
        List<JigsawJunction> junctions = beard.junctions().stream()
                .filter(junction -> junction.x() > minX - 12 && junction.z() > minZ - 12 && junction.x() < minX + 15 + 12 && junction.z() < minZ + 15 + 12)
                .map(junction -> new JigsawJunction(junction.x(), junction.groundY(), junction.z(), 0, StructureTemplatePool.Projection.RIGID)).toList();
        BoundingBox around = pieces.getFirst().box();
        for (Beardifier.Rigid piece : pieces) {
            around = BoundingBox.encapsulating(around, piece.box());
        }
        for (JigsawJunction junction : junctions) {
            around = BoundingBox.encapsulating(around, new BoundingBox(new BlockPos(junction.getSourceX(), junction.getSourceGroundY(), junction.getSourceZ())));
        }
        return new Beardifier(pieces, junctions, around.inflatedBy(24));
    }

    private void compare(ProtoChunk expected, LandChunk actual) {
        compareBlocks(expected, actual);
        compareBiomes(expected, actual);
        compareHeights(expected, actual);
        compareUpdates(expected, actual);
        comparePacked(actual, actual.pack());
    }

    /** Compares the bare columns of a square, one by one and all heights at once. */
    void compareColumns(int blockX, int blockZ, int step, int size) {
        int[] surfaces = new int[size * size];
        int[] floors = new int[size * size];
        generator.heights(blockX, blockZ, step, size, surfaces, floors);
        for (int i = 0; i < size * size; i++) {
            int x = blockX + i / size * step;
            int z = blockZ + i % size * step;
            NoiseColumn expected = game.column(x, z);
            int surface = expected.topBlockY() + 1;
            int floor = expected.findTopSolidBlockY() + 1;
            LandColumn actual = generator.column(x, z);
            columns++;
            if (surface != surfaces[i] || floor != floors[i] || surface != actual.surface() || floor != actual.floor()) {
                wrongHeights++;
                example("column", x, 0, z, surface + "/" + floor, surfaces[i] + "/" + floors[i] + " and " + actual.surface() + "/" + actual.floor());
            }
            for (int y = dimension.minY(); y < dimension.minY() + dimension.height(); y++) {
                BlockState want = expected.getBlock(y);
                int have = actual.block(y);
                blocks++;
                if (want != (have == LandColumn.ROCK ? NoiseColumn.SOLID : states[have])) {
                    wrongBlocks++;
                    example("block of a column", x, y, z, want, have);
                }
            }
            Holder<Biome> biome = game.biome(x, surface, z);
            Holder<?> found = biomes[generator.biome(x, surface, z)];
            biomeCells++;
            if (biome != found) {
                wrongBiomeCells++;
                example("biome", x, surface, z, biome, found);
            }
        }
    }

    /** The copy for caches has to answer the same as the chunk it came from. */
    private void comparePacked(LandChunk land, PackedLand packed) {
        boolean equal = land.x() == packed.x() && land.z() == packed.z() && land.minY() == packed.minY() && land.height() == packed.height();
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                equal &= land.surface(x, z) == packed.surface(x, z) && land.floor(x, z) == packed.floor(x, z);
                for (int y = land.minY() - 1; y <= land.minY() + land.height(); y++) {
                    equal &= land.block(x, y, z) == packed.block(x, y, z);
                }
            }
        }
        for (int cell = 0; cell < 4 * 4 * (land.height() >> 2); cell++) {
            equal &= land.biome(cell >> 2 & 3, cell >> 4, cell & 3) == packed.biome(cell >> 2 & 3, cell >> 4, cell & 3);
        }
        List<Integer> updates = new ArrayList<>();
        land.updates((x, y, z) -> updates.addAll(List.of(x, y, z)));
        List<Integer> packedUpdates = new ArrayList<>();
        packed.updates((x, y, z) -> packedUpdates.addAll(List.of(x, y, z)));
        packedBytes += packed.bytes();
        if (!equal || !updates.equals(packedUpdates)) {
            wrongPacked++;
            example("packed chunk", land.x(), 0, land.z(), "the chunk", "another copy");
        }
    }

    private void compareBlocks(ProtoChunk expected, LandChunk actual) {
        BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                for (int y = dimension.minY(); y < dimension.minY() + dimension.height(); y++) {
                    BlockState want = expected.getBlockState(position.set(x, y, z));
                    BlockState have = states[actual.block(x, y, z)];
                    blocks++;
                    if (!want.isAir()) {
                        placed.merge(want.toString(), 1L, Long::sum);
                    }
                    if (want != have) {
                        wrongBlocks++;
                        example("block", actual.x() * WIDTH + x, y, actual.z() * WIDTH + z, want, have);
                    }
                }
            }
        }
    }

    private void compareBiomes(ProtoChunk expected, LandChunk actual) {
        int minX = actual.x() * WIDTH;
        int minZ = actual.z() * WIDTH;
        blockBiomes.fill(actual.x(), actual.z());
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                for (int y = 0; y < dimension.height(); y++) {
                    int blockY = dimension.minY() + y;
                    if ((x & 3) == 0 && (y & 3) == 0 && (z & 3) == 0) {
                        Holder<Biome> want = expected.getNoiseBiomeChunk().getNoiseBiome(minX + x >> 2, blockY >> 2, minZ + z >> 2);
                        Holder<?> have = biomes[actual.biome(x >> 2, y >> 2, z >> 2)];
                        biomeCells++;
                        if (want != have) {
                            wrongBiomeCells++;
                            example("biome cell", minX + x, blockY, minZ + z, want, have);
                        }
                    }
                    if (expected.getBiome(x, blockY, z) != biomes[blockBiomes.at(x, blockY, z)]) {
                        wrongBlockBiomes++;
                    }
                }
            }
        }
    }

    private void compareHeights(ProtoChunk expected, LandChunk actual) {
        Heightmap.primeHeightmaps(expected, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                columns++;
                int surface = expected.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) + 1;
                int floor = expected.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) + 1;
                if (surface != actual.surface(x, z) || floor != actual.floor(x, z)) {
                    wrongHeights++;
                    example("height", actual.x() * WIDTH + x, 0, actual.z() * WIDTH + z, surface + "/" + floor, actual.surface(x, z) + "/" + actual.floor(x, z));
                }
            }
        }
    }

    private void compareUpdates(ProtoChunk expected, LandChunk actual) {
        int size = WIDTH * WIDTH * dimension.height();
        BitSet want = new BitSet(size);
        ShortList[] sections = expected.getPostProcessing();
        for (int section = 0; section < sections.length; section++) {
            if (sections[section] != null) {
                for (short packed : sections[section]) {
                    int y = section * WIDTH + (packed >> 4 & 15);
                    want.set(((packed & 15) * WIDTH + (packed >> 8 & 15)) * dimension.height() + y);
                }
            }
        }
        BitSet have = new BitSet(size);
        actual.updates((x, y, z) -> have.set((x * WIDTH + z) * dimension.height() + y - dimension.minY()));
        want.xor(have);
        wrongUpdates += want.cardinality();
    }

    private void example(String kind, int x, int y, int z, Object want, Object have) {
        if (exampleCount++ < EXAMPLES) {
            examples.append("\n  ").append(kind).append(' ').append(x).append(' ').append(y).append(' ').append(z).append(": the game has ").append(want).append(", the interpreter ").append(have);
        }
    }

    boolean isEqual() {
        return wrongBlocks + wrongBiomeCells + wrongBlockBiomes + wrongHeights + wrongUpdates + wrongPacked == 0L;
    }

    /** How many blocks the carvers of the game took. */
    long carved() {
        return game.carved();
    }

    /** How often the game placed each block. */
    Map<String, Long> placed() {
        return placed;
    }

    @Override
    public String toString() {
        return blocks + " blocks, " + game.carved() + " in caves of carvers, " + wrongBlocks + " differ; " + biomeCells + " biome cells, " + wrongBiomeCells + " differ; "
                + wrongBlockBiomes + " block biomes differ; " + columns + " columns, " + wrongHeights + " heights differ; "
                + wrongUpdates + " fluid updates differ; " + wrongPacked + " packed chunks differ, "
                + packedBytes + " bytes" + examples;
    }
}
