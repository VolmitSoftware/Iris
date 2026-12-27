package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class NativeChunkRegenerationTest {
    private static final BlockPos GLOWSTONE_AT = new BlockPos(1, 2, 3);
    private static final BlockPos BARREL_AT = new BlockPos(6, 7, 8);

    private final BlockState air = Blocks.AIR.defaultBlockState();
    private final BlockState glowstone = Blocks.GLOWSTONE.defaultBlockState();
    private final BlockState barrel = Blocks.BARREL.defaultBlockState();
    private RegenerationFixture world;
    private LevelChunk chunk;
    private NativeChunkRegeneration regeneration;
    private NativeRegenerationRegion region;
    private Entity previousEntity;
    private Entity neighbourEntity;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void open() throws Exception {
        world = new RegenerationFixture();
        chunk = world.load(0, 0);
        previousEntity = entity(0, 0);
        neighbourEntity = entity(-1, 0);
        when(world.level.getEntities(isNull(Entity.class), any(), any())).thenAnswer(call -> {
            Predicate<Entity> wanted = call.getArgument(2);
            return Stream.of(previousEntity, neighbourEntity).filter(wanted).toList();
        });
        NativeWorld nativeWorld = mock(NativeWorld.class);
        when(nativeWorld.nativeHandle()).thenReturn(world.level);
        regeneration = new NativeChunkRegeneration(nativeWorld);
        region = regeneration.open(0, 0).join();
    }

    @Test
    public void theServerThreadNeverWaitsForTheStartsOfStructures() {
        Structure village = mock(Structure.class);
        ChunkAccess origin = mock(ChunkAccess.class);
        when(origin.getPos()).thenReturn(new ChunkPos(7, 0));
        when(origin.getAllStarts()).thenReturn(Map.of(village, mock(StructureStart.class)));
        chunk.setAllReferences(Map.of(village, new LongOpenHashSet(List.of(ChunkPos.pack(7, 0)))));
        AtomicReference<Thread> asking = new AtomicReference<>();
        when(world.chunks.getChunkFuture(7, 0, ChunkStatus.STRUCTURE_STARTS, true)).thenAnswer(call -> {
            asking.set(Thread.currentThread());
            return CompletableFuture.completedFuture(ChunkResult.of(origin));
        });

        region = regeneration.open(0, 0).join();

        assertNotSame(Thread.currentThread(), asking.get());
        assertEquals(1, region.getChunk(7, 0, ChunkStatus.STRUCTURE_STARTS).getAllStarts().size());
        verify(world.level, never()).getChunk(anyInt(), anyInt(), any());
    }

    @Test
    public void theMantleArrivesBetweenTheBlocksAndTheirBlockEntities() {
        BlockEntity previousTile = new ChestBlockEntity(BARREL_AT, Blocks.CHEST.defaultBlockState());
        set(BARREL_AT, Blocks.CHEST.defaultBlockState());
        chunk.setBlockEntity(previousTile);
        region.setBlock(BARREL_AT, barrel, 2);

        regeneration.apply(region, () -> {
            assertEquals(barrel, chunk.getBlockState(BARREL_AT));
            assertEquals(Map.of(), chunk.getBlockEntities());
        }, () -> assertTrue(chunk.getBlockEntities().get(BARREL_AT) instanceof BarrelBlockEntity));

        assertEquals(1, chunk.getBlockEntities().size());
        assertTrue(previousTile.isRemoved());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void theChunkKeepsItsSectionsAndTakesBlocksAndBiomes() {
        LevelChunkSection section = chunk.getSection(0);
        set(GLOWSTONE_AT, glowstone);
        region.setBlock(BARREL_AT, barrel, 2);
        ((PalettedContainer<Holder<Biome>>) region.chunk().getSection(0).getBiomes()).set(1, 2, 3, world.desert);

        regeneration.apply(region, () -> {}, () -> {});

        assertSame(section, chunk.getSection(0));
        assertEquals(air, chunk.getBlockState(GLOWSTONE_AT));
        assertEquals(barrel, chunk.getBlockState(BARREL_AT));
        assertEquals(world.desert, section.getBiomes().get(1, 2, 3));
    }

    @Test
    public void lightIsCheckedWhereItChanged() {
        set(GLOWSTONE_AT, glowstone);
        region.setBlock(GLOWSTONE_AT, glowstone, 2);
        region.setBlock(BARREL_AT, glowstone, 2);

        regeneration.apply(region, () -> {}, () -> {});

        verify(chunk).initializeLightSources();
        verify(world.lights).checkBlock(BARREL_AT);
        verify(world.lights, never()).checkBlock(GLOWSTONE_AT);
    }

    @Test
    public void workstationsFollowTheBlocks() {
        set(BARREL_AT, Blocks.LECTERN.defaultBlockState());
        region.setBlock(GLOWSTONE_AT, glowstone, 2);

        regeneration.apply(region, () -> {}, () -> {});

        verify(world.level).updatePOIOnBlockStateChange(BARREL_AT, Blocks.LECTERN.defaultBlockState(), air);
        verify(world.level, never()).updatePOIOnBlockStateChange(eq(GLOWSTONE_AT), any(), any());
    }

    @Test
    public void previousEntitiesLeaveOnlyOnceTheChunkIsComplete() {
        regeneration.apply(region, () -> {}, () -> verify(previousEntity, never()).discard());

        verify(previousEntity).discard();
    }

    @Test
    public void anEntityThatReachesInFromTheNextChunkStays() {
        regeneration.apply(region, () -> {}, () -> {});

        verify(neighbourEntity, never()).discard();
    }

    @Test
    public void aFailingUpdateLeavesTheEntitiesOfTheChunkAlone() {
        try {
            regeneration.apply(region, () -> {}, () -> {
                throw new IllegalStateException("update");
            });
            fail();
        } catch (IllegalStateException failure) {
            assertEquals("update", failure.getMessage());
        }
        verify(previousEntity, never()).discard();
    }

    private static Entity entity(int chunkX, int chunkZ) {
        Entity entity = mock(Entity.class);
        when(entity.chunkPosition()).thenReturn(new ChunkPos(chunkX, chunkZ));
        return entity;
    }

    private void set(BlockPos position, BlockState state) {
        chunk.getSection(0).setBlockState(position.getX(), position.getY(), position.getZ(), state, false);
    }
}
