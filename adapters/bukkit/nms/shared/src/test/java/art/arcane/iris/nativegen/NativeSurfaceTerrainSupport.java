package art.arcane.iris.nativegen;

import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.IdMapper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.LegacySinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockStateMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.junit.BeforeClass;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertTrue;

public abstract class NativeSurfaceTerrainSupport {
    static final long TEST_SEED = 8675309L;

    @BeforeClass
    public static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    static NativeStructureSurfaceFitter.SurfaceAnchor anchor(int meetY, int strength) {
        return new NativeStructureSurfaceFitter.SurfaceAnchor(0, 4, 0, 4, meetY, strength);
    }

    static PoolElementStructurePiece rigidPiece(BoundingBox bounds, int groundLevelDelta) {
        StructurePoolElement element = StructurePoolElement.single(
                "minecraft:empty").apply(StructureTemplatePool.Projection.RIGID);
        return new PoolElementStructurePiece(
                null, element,
                new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                groundLevelDelta, Rotation.NONE, bounds,
                LiquidSettings.APPLY_WATERLOGGING);
    }

    static PoolElementStructurePiece rigidTemplatePiece(
            StructurePoolElement element, BoundingBox bounds,
            int groundLevelDelta, Rotation rotation) {
        return new PoolElementStructurePiece(
                null, element,
                new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                groundLevelDelta, rotation, bounds,
                LiquidSettings.APPLY_WATERLOGGING);
    }

    static StructureStart rigidSurfaceStart(List<PoolElementStructurePiece> pieces) {
        return rigidSurfaceStart(pieces, TerrainAdjustment.BEARD_BOX);
    }

    static StructureStart rigidSurfaceStart(
            List<PoolElementStructurePiece> pieces, TerrainAdjustment adjustment) {
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(
                        HolderSet.empty(), Map.of(),
                        GenerationStep.Decoration.SURFACE_STRUCTURES,
                        adjustment));
        List<StructurePiece> structurePieces = new ArrayList<>(pieces);
        return new StructureStart(
                structure, new ChunkPos(0, 0), 0,
                new PiecesContainer(structurePieces));
    }

    static NativeStructureTerrainIntegrator.TerrainTarget surfaceTarget(
            StructureStart start) {
        return surfaceTarget(start, StructureTerrainMode.SOURCE);
    }

    static NativeStructureTerrainIntegrator.TerrainTarget surfaceTarget(
            StructureStart start, StructureTerrainMode mode) {
        return new NativeStructureTerrainIntegrator.TerrainTarget(
                "nova_structures:tavern_oak", start,
                new IrisStructureTerrain().setMode(mode));
    }

    static StructureTemplate.StructureBlockInfo block(
            int x, int y, int z, BlockState state) {
        return new StructureTemplate.StructureBlockInfo(
                new BlockPos(x, y, z), state, null);
    }

    static Map<BlockPos, BlockState> supportTerrain(int minimumX, int maximumX) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = minimumX; x <= maximumX; x++) {
            put(blocks, x, 61, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, x, 62, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        return blocks;
    }

    static Map<BlockPos, BlockState> flatTerrain(BoundingBox area, int surfaceY) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                put(blocks, x, surfaceY - 1, z, Blocks.DIRT.defaultBlockState());
                put(blocks, x, surfaceY, z, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        return blocks;
    }

    static StructureTemplateManager forbiddenTemplateManager() {
        throw new AssertionError("Bounding-box carve columns must not resolve templates");
    }

    static Map<BlockPos, BlockState> fill(BoundingBox area) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                for (int y = area.minY(); y <= area.maxY(); y++) {
                    put(blocks, x, y, z, Blocks.STONE.defaultBlockState());
                }
            }
        }
        return blocks;
    }

    static StructureTemplate template(
            List<StructureTemplate.StructureBlockInfo> blocks) throws Exception {
        Constructor<StructureTemplate.Palette> constructor =
                StructureTemplate.Palette.class.getDeclaredConstructor(List.class);
        assertTrue(constructor.trySetAccessible());
        StructureTemplate.Palette palette = constructor.newInstance(blocks);
        StructureTemplate template = new StructureTemplate();
        template.palettes.add(palette);
        return template;
    }

    static final class InlineSinglePoolElement extends SinglePoolElement {
        InlineSinglePoolElement(StructureTemplate template) {
            this(template, List.of());
        }

        InlineSinglePoolElement(
                StructureTemplate template, List<StructureProcessor> processors) {
            this(template, processors, StructureTemplatePool.Projection.RIGID);
        }

        InlineSinglePoolElement(
                StructureTemplate template, List<StructureProcessor> processors,
                StructureTemplatePool.Projection projection) {
            super(Either.right(template),
                    Holder.direct(new StructureProcessorList(processors)),
                    projection,
                    Optional.<LiquidSettings>empty());
        }
    }

    static final class InlineLegacyPoolElement extends LegacySinglePoolElement {
        InlineLegacyPoolElement(StructureTemplate template) {
            super(Either.right(template),
                    Holder.direct(new StructureProcessorList(List.of())),
                    StructureTemplatePool.Projection.RIGID,
                    Optional.<LiquidSettings>empty());
        }
    }

    static StructureProcessor replaceBlockProcessor(BlockState source, BlockState replacement) {
        // Vanilla RuleProcessor instead of a custom StructureProcessor subtype: StructureProcessor
        // is an abstract class on 26.1.2 and an interface on 26.2, so a direct subtype cannot
        // compile against both dev bundles. BlockStateMatchTest matches the exact source state,
        // matching the previous custom processor's identity-equality semantics.
        return new RuleProcessor(List.of(new ProcessorRule(
                new BlockStateMatchTest(source), AlwaysTrueTest.INSTANCE, replacement)));
    }

    static StructureStart desertStart() {
        return desertStart(TerrainAdjustment.NONE);
    }

    static StructureStart desertStart(TerrainAdjustment adjustment) {
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(
                        HolderSet.empty(), Map.of(),
                        GenerationStep.Decoration.SURFACE_STRUCTURES, adjustment));
        DesertPyramidPiece piece = new DesertPyramidPiece(RandomSource.create(7L), 0, 0);
        return new StructureStart(
                structure, new ChunkPos(0, 0), 0, new PiecesContainer(List.of(piece)));
    }

    static WorldGenLevel world(Map<BlockPos, BlockState> blocks) {
        InvocationHandler handler = (proxy, method, arguments) -> {
            String methodName = method.getName();
            if (methodName.equals("getBlockState")) {
                BlockPos position = (BlockPos) arguments[0];
                return state(blocks, position.getX(), position.getY(), position.getZ());
            }
            if (methodName.equals("setBlock")) {
                BlockPos position = (BlockPos) arguments[0];
                BlockState blockState = (BlockState) arguments[1];
                put(blocks, position.getX(), position.getY(), position.getZ(), blockState);
                return true;
            }
            if (methodName.equals("getSeed")) {
                return TEST_SEED;
            }
            if (methodName.equals("getHeight")) {
                int x = (int) arguments[1];
                int z = (int) arguments[2];
                int highest = Integer.MIN_VALUE;
                for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
                    BlockPos position = entry.getKey();
                    if (position.getX() == x && position.getZ() == z
                            && !entry.getValue().isAir()) {
                        highest = Math.max(highest, position.getY());
                    }
                }
                return highest == Integer.MIN_VALUE ? 0 : highest + 1;
            }
            if (methodName.equals("getLevel")) {
                return null;
            }
            if (methodName.equals("holderLookup")) {
                return BuiltInRegistries.BLOCK;
            }
            if (methodName.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (methodName.equals("equals")) {
                return proxy == arguments[0];
            }
            if (methodName.equals("toString")) {
                return "surface-test-world";
            }
            throw new UnsupportedOperationException(method.toString());
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, handler);
    }

    static WorldGenLevel world(ChunkAccess chunk) {
        InvocationHandler handler = (proxy, method, arguments) -> {
            String methodName = method.getName();
            if (methodName.equals("getBlockState")) {
                return chunk.getBlockState((BlockPos) arguments[0]);
            }
            if (methodName.equals("setBlock")) {
                return chunk.setBlockState(
                        ((BlockPos) arguments[0]).immutable(),
                        (BlockState) arguments[1], (int) arguments[2]) != null;
            }
            if (methodName.equals("getSeed")) {
                return TEST_SEED;
            }
            if (methodName.equals("getHeight") && arguments != null && arguments.length == 3) {
                return chunk.getHeight((Heightmap.Types) arguments[0], (int) arguments[1], (int) arguments[2]) + 1;
            }
            if (methodName.equals("getLevel")) {
                return null;
            }
            if (methodName.equals("holderLookup")) {
                return BuiltInRegistries.BLOCK;
            }
            if (methodName.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (methodName.equals("equals")) {
                return proxy == arguments[0];
            }
            if (methodName.equals("toString")) {
                return "surface-test-chunk-world";
            }
            throw new UnsupportedOperationException(method.toString());
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, handler);
    }

    static void write(ProtoChunk chunk, int x, int y, int z, BlockState state) {
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        section.setBlockState(x, y & 15, z, state, false);
    }

    // Vanilla still uses this Mojang-deprecated API and offers no replacement; the test mirrors it.
    @SuppressWarnings("deprecation")
    static PalettedContainerFactory containerFactory() {
        Strategy<BlockState> blockStates = Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY);
        BlockState air = Blocks.AIR.defaultBlockState();
        IdMapper<Holder<Biome>> biomeIds = new IdMapper<>();
        Holder<Biome> defaultBiome = Holder.direct((Biome) null);
        biomeIds.add(defaultBiome);
        Strategy<Holder<Biome>> biomes = Strategy.createForBiomes(biomeIds);
        Codec<Holder<Biome>> biomeCodec = Codec.STRING.xmap(
                name -> defaultBiome, holder -> "iris-test-biome");
        return new PalettedContainerFactory(
                blockStates,
                air,
                PalettedContainer.codecRW(BlockState.CODEC, blockStates, air),
                biomes,
                defaultBiome,
                PalettedContainer.codecRO(biomeCodec, biomes, defaultBiome),
                PalettedContainer.codecRW(biomeCodec, biomes, defaultBiome));
    }

    static void put(Map<BlockPos, BlockState> blocks,
                            int x, int y, int z, BlockState state) {
        blocks.put(new BlockPos(x, y, z), state);
    }

    static BlockState state(Map<BlockPos, BlockState> blocks, int x, int y, int z) {
        return blocks.getOrDefault(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
    }
}
