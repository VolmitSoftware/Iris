package art.arcane.iris.probe;

import io.papermc.paper.configuration.WorldConfiguration;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.ticks.SavedTick;
import org.bukkit.craftbukkit.CraftWorld;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.IntBinaryOperator;
import java.util.function.IntSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** A few chunks that features can be placed in through the game's own region, without a server. */
final class LandFeatureWorld {
    private static final WorldConfiguration PAPER = paper();
    private static final ChunkStep FEATURES = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES);

    private final ServerLevel level = mock(ServerLevel.class, withSettings().stubOnly());
    private final Map<Long, ProtoChunk> chunks;
    private final RegistryAccess registries;

    LandFeatureWorld(Options options, Map<Long, ProtoChunk> chunks) {
        this.chunks = chunks;
        this.registries = options.registries();
        LevelHeightAccessor heights = LevelHeightAccessor.create(options.type().minY(), options.type().height());
        RandomState random = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE), options.seed(), options.generator(), heights);
        ServerChunkCache source = mock(ServerChunkCache.class, withSettings().stubOnly());
        when(source.randomState()).thenReturn(random);
        when(source.getGenerator()).thenReturn(options.generator());
        MinecraftServer server = mock(MinecraftServer.class, withSettings().stubOnly());
        when(server.getStructureTemplateManager()).thenReturn(options.templates());
        when(level.getSeed()).thenReturn(options.seed());
        when(level.getLevelData()).thenReturn(mock(LevelData.class, withSettings().stubOnly()));
        when(level.getChunkSource()).thenReturn(source);
        when(level.dimensionType()).thenReturn(options.type());
        when(level.registryAccess()).thenReturn(registries);
        when(level.enabledFeatures()).thenReturn(FeatureFlags.DEFAULT_FLAGS);
        when(level.getServer()).thenReturn(server);
        when(level.getStructureTemplateManager()).thenReturn(options.templates());
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        CraftWorld bukkit = mock(CraftWorld.class, withSettings().stubOnly());
        when(bukkit.getUID()).thenReturn(new UUID(0L, 0L));
        when(level.getWorld()).thenReturn(bukkit);
        when(level.paperConfig()).thenReturn(PAPER);
        when(level.getMinY()).thenReturn(options.type().minY());
        when(level.getHeight()).thenReturn(options.type().height());
        when(level.getSeaLevel()).thenAnswer(ignored -> options.seaLevel().getAsInt());
    }

    /** What the constructor of an entity reads, and the seeds of Minecraft for every feature. */
    private static WorldConfiguration paper() {
        WorldConfiguration paper = WorldgenStageBench.paperConfiguredLevel().paperConfig();
        paper.entities = paper.new Entities();
        paper.entities.activationRange = paper.entities.new ActivationRange();
        paper.entities.spawning = paper.entities.new Spawning();
        paper.featureSeeds = paper.new FeatureSeeds();
        paper.featureSeeds.features = new Reference2LongOpenHashMap<>();
        paper.featureSeeds.features.defaultReturnValue(-1L);
        return paper;
    }

    WorldGenRegion region(int chunkX, int chunkZ) {
        StaticCache2D<GenerationChunkHolder> holders = StaticCache2D.create(chunkX, chunkZ, FEATURES.directDependencies().size() - 1, (x, z) -> {
            GenerationChunkHolder holder = mock(GenerationChunkHolder.class, withSettings().stubOnly());
            when(holder.getChunkIfPresentUnchecked(any())).thenReturn(chunks.get(ChunkPos.pack(x, z)));
            return holder;
        });
        return new WorldGenRegion(level, holders, FEATURES, chunk(chunkX, chunkZ));
    }

    ProtoChunk chunk(int chunkX, int chunkZ) {
        return chunks.get(ChunkPos.pack(chunkX, chunkZ));
    }

    BlockState block(int x, int y, int z) {
        return chunk(x >> 4, z >> 4).getBlockState(new BlockPos(x, y, z));
    }

    /** All but the blocks that features leave in a chunk, with every height counted from the land's own zero. */
    Map<String, String> notes(int chunkX, int chunkZ, int offset) {
        ProtoChunk chunk = chunk(chunkX, chunkZ);
        Map<String, String> notes = new TreeMap<>();
        for (BlockPos position : chunk.getBlockEntitiesPos()) {
            CompoundTag tag = chunk.getBlockEntityNbtForSaving(position, registries).copy();
            tag.putInt("y", tag.getIntOr("y", 0) - offset);
            notes.put("block entity " + position.below(offset).toShortString(), tag.toString());
        }
        List<String> entities = new ArrayList<>();
        for (CompoundTag entity : chunk.getEntities()) {
            CompoundTag tag = entity.copy();
            double y = tag.getListOrEmpty("Pos").getDoubleOr(1, 0.0D) - offset;
            tag.remove("UUID");
            tag.remove("Pos");
            entities.add(y + " " + tag);
        }
        notes.put("entities", String.join("\n", entities));
        notes.put("block ticks", ticks(chunk.getTicksForSerialization(0L).blocks(), offset));
        notes.put("fluid ticks", ticks(chunk.getTicksForSerialization(0L).fluids(), offset));
        List<String> marks = new ArrayList<>();
        for (int section = 0; section < chunk.getSectionsCount(); section++) {
            if (chunk.getPostProcessing()[section] != null) {
                int sectionY = chunk.getSectionYFromSectionIndex(section);
                chunk.getPostProcessing()[section].forEach((short packed) ->
                        marks.add(ProtoChunk.unpackOffsetCoordinates(packed, sectionY, chunk.getPos()).below(offset).toShortString()));
            }
        }
        notes.put("post processing", String.join(" ", marks.stream().sorted().toList()));
        for (Heightmap.Types type : Heightmap.Types.values()) {
            StringBuilder heights = new StringBuilder();
            for (int column = 0; column < 256; column++) {
                int height = chunk.getHeight(type, column & 15, column >> 4) + 1;
                heights.append(height == chunk.getMinY() ? "none" : height - offset).append(' ');
            }
            notes.put("heights " + type, heights.toString());
        }
        return notes;
    }

    private static <T> String ticks(List<SavedTick<T>> ticks, int offset) {
        return String.join("\n", ticks.stream()
                .map(tick -> tick.type() + " " + tick.pos().below(offset).toShortString() + " " + tick.delay() + " " + tick.priority()).toList());
    }

    /** Makes a chunk ready for features. */
    static ProtoChunk ready(ProtoChunk chunk) {
        Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));
        chunk.setPersistedStatus(ChunkStatus.TERRAIN);
        return chunk;
    }

    /** The same chunk in a world of other heights, each column moved up. Its biomes stay unset. */
    static ProtoChunk moved(ProtoChunk source, DimensionType type, RegistryAccess registries, IntBinaryOperator shift) {
        ProtoChunk chunk = new ProtoChunk(source.getPos(), UpgradeData.EMPTY, LevelHeightAccessor.create(type.minY(), type.height()),
                PalettedContainerFactory.create(registries), null);
        for (int column = 0; column < 256; column++) {
            int x = source.getPos().getBlockX(column & 15);
            int z = source.getPos().getBlockZ(column >> 4);
            int moved = shift.applyAsInt(x, z);
            for (int y = source.getMinY(); y <= source.getMaxY(); y++) {
                BlockState state = source.getBlockState(new BlockPos(x, y, z));
                if (!state.isAir() && chunk.isInsideBuildHeight(y + moved)) {
                    chunk.getSection(chunk.getSectionIndex(y + moved)).setBlockState(x & 15, y + moved & 15, z & 15, state, false);
                }
            }
        }
        for (int section = 0; section < source.getSectionsCount(); section++) {
            if (source.getPostProcessing()[section] != null) {
                int sectionY = source.getSectionYFromSectionIndex(section);
                source.getPostProcessing()[section].forEach((short packed) -> {
                    BlockPos position = ProtoChunk.unpackOffsetCoordinates(packed, sectionY, source.getPos());
                    chunk.markPosForPostProcessing(position.above(shift.applyAsInt(position.getX(), position.getZ())));
                });
            }
        }
        return ready(chunk);
    }

    static void setBiomes(ProtoChunk chunk, ProtoChunk source, int offset) {
        for (int section = 0; section < chunk.getSectionsCount(); section++) {
            int minimumY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(section));
            for (int block = 0; block < 4096; block++) {
                Holder<Biome> biome = source.getBiome(block & 15, Math.clamp(minimumY + (block >> 8) - offset, source.getMinY(), source.getMaxY()), block >> 4 & 15);
                chunk.getSection(section).setBiome(block & 15, block >> 8, block >> 4 & 15, biome);
            }
        }
    }

    record Options(RegistryAccess registries, DimensionType type, ChunkGenerator generator, long seed, IntSupplier seaLevel,
                   StructureTemplateManager templates) {
    }
}
