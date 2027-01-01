package art.arcane.iris.world.runtime;

import art.arcane.iris.generation.chunk.TerrainChunk;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.platform.bukkit.chunk.TicketHolder;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.world.history.RegenerationPass;
import art.arcane.volmlib.nativelib.terrain.BukkitTerrainBuffer;
import art.arcane.volmlib.nativelib.terrain.NativeSavedChunkRequest;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainAccess;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class InPlaceChunkRegeneratorContentTest {
    private static final long SESSION = 17L;

    private final IrisEngine engine = mock(IrisEngine.class);
    private final World world = mock(World.class);
    private final TicketHolder tickets = mock(TicketHolder.class);
    private final Chunk chunk = mock(Chunk.class);
    private final Entity villager = mock(Entity.class);
    private final Player player = mock(Player.class);
    private final BlockState oldTile = mock(BlockState.class);
    private final INMSBinding binding = mock(INMSBinding.class);
    private final Runnable install = mock(Runnable.class);
    private final Runnable restoreBiomes = mock(Runnable.class);
    private final NativeTerrainAccess.ReferencedStructures structures = mock(NativeTerrainAccess.ReferencedStructures.class);
    private final NativeTerrainAccess.PlacedContent placed = mock(NativeTerrainAccess.PlacedContent.class);
    private final Near near = new Near();
    private final TerrainChunk terrain = mock(TerrainChunk.class);
    private final InPlaceChunkRegenerator regenerator =
            new InPlaceChunkRegenerator(world, tickets, engine, mock(VolmitSender.class), 2, 3, 0);

    public InPlaceChunkRegeneratorContentTest() {
        EngineMantle engineMantle = mock(EngineMantle.class);
        when(engineMantle.getMantle()).thenReturn(mock(Mantle.class));
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getGenerationSessionId()).thenReturn(SESSION);
        when(world.getChunkAt(2, 3, false)).thenReturn(chunk);
        when(chunk.getChunkSnapshot(false, false, false)).thenReturn(mock(ChunkSnapshot.class));
        when(chunk.getEntities()).thenReturn(new Entity[]{villager, player});
        when(chunk.getTileEntities()).thenReturn(new BlockState[]{oldTile});
        when(binding.applyChunkBlocks(chunk, terrain)).thenReturn(true);
        when(binding.placeContent(eq(structures), any())).thenReturn(placed);
        when(binding.rememberBiomes(chunk)).thenReturn(restoreBiomes);
    }

    @Test
    public void theStageOnlySeesTheNewTerrainInTheContextOfTheEngine() {
        when(binding.placeContent(eq(structures), any())).thenAnswer(call -> {
            assertSame(engine, IrisContext.get().getEngine());
            assertEquals(SESSION, IrisContext.get().getGenerationSessionId());
            return placed;
        });
        try (MockedStatic<INMS> nms = nms()) {
            replacementWith(structures);

            verify(binding).placeContent(eq(structures), any());
            verifyNoInteractions(world, chunk, placed);
            assertNull(IrisContext.get());
        }
    }

    @Test
    public void structuresFollowTheMantleAndTheirEntitiesReplaceTheOldOnes() {
        try (MockedStatic<INMS> nms = nms();
             MockedStatic<EngineBukkitOps> ops = mockStatic(EngineBukkitOps.class)) {
            apply();

            InOrder order = inOrder(binding, install, placed, EngineBukkitOps.class, villager, world);
            order.verify(binding).resetBlockEntities(chunk);
            order.verify(binding).applyChunkBlocks(chunk, terrain);
            order.verify(install).run();
            order.verify(placed).writeTo(chunk);
            order.verify(ops, () -> EngineBukkitOps.updateChunk(any(), any(), any()));
            order.verify(villager).remove();
            order.verify(placed).addEntities();
            order.verify(world).refreshChunk(2, 3);
            verify(player, never()).remove();
            verify(world, never()).setBiome(anyInt(), anyInt(), anyInt(), any(Biome.class));
            verify(chunk, never()).getBlock(anyInt(), anyInt(), anyInt());
            verifyNoInteractions(restoreBiomes);
        }
    }

    @Test
    public void aFailedWriteLeavesOldEntitiesAndTiles() {
        IllegalStateException failure = new IllegalStateException("write");
        doThrow(failure).when(placed).writeTo(chunk);
        try (MockedStatic<INMS> nms = nms();
             MockedStatic<EngineBukkitOps> ops = mockStatic(EngineBukkitOps.class)) {
            assertSame(failure, assertThrows(IllegalStateException.class, this::apply));

            InOrder order = inOrder(binding, restoreBiomes, oldTile);
            order.verify(binding).rememberBiomes(chunk);
            order.verify(binding).applyChunkBlocks(chunk, terrain);
            order.verify(binding).resetBlockEntities(chunk);
            order.verify(restoreBiomes).run();
            order.verify(oldTile).update(true, false);
            verify(villager, never()).remove();
            verify(player, never()).remove();
            verify(placed, never()).addEntities();
            ops.verifyNoInteractions();
        }
    }

    @Test
    public void aFailedUpdateAddsNoStructureEntities() {
        try (MockedStatic<INMS> nms = nms();
             MockedStatic<EngineBukkitOps> ops = mockStatic(EngineBukkitOps.class)) {
            ops.when(() -> EngineBukkitOps.updateChunk(any(), any(), any())).thenThrow(new IllegalStateException("update"));

            assertThrows(IllegalStateException.class, this::apply);

            InOrder order = inOrder(binding, restoreBiomes, oldTile);
            order.verify(binding).rememberBiomes(chunk);
            order.verify(binding).applyChunkBlocks(chunk, terrain);
            order.verify(binding).resetBlockEntities(chunk);
            order.verify(restoreBiomes).run();
            order.verify(oldTile).update(true, false);
            verify(villager, never()).remove();
            verify(player, never()).remove();
            verify(placed, never()).addEntities();
        }
    }

    @Test
    public void theGroundAroundComesFromThePass() {
        when(binding.placeContent(eq(structures), any())).thenAnswer(call -> {
            NativeTerrainAccess.ReplacedSurroundings around = call.getArgument(1);
            assertSame(near.ground, around.ground(3, 3));
            around.within(3, 3, () -> {
                assertEquals(List.of("at 3,3", "within 3,3"), near.calls);
                assertSame(engine, IrisContext.get().getEngine());
            });
            return placed;
        });
        try (MockedStatic<INMS> nms = nms()) {
            replacementWith(structures);

            assertEquals(2, near.calls.size());
        }
    }

    @Test
    public void theTerrainOfAGroundIsOnlyMadeWhenItIsAskedFor() {
        ArgumentCaptor<Supplier<BukkitTerrainBuffer>> blocks = ArgumentCaptor.captor();
        when(binding.replacedGround(eq(world), eq(3), eq(3), blocks.capture())).thenReturn(near.ground);
        AtomicInteger made = new AtomicInteger();
        try (MockedStatic<INMS> nms = nms()) {
            assertSame(near.ground, regenerator.ground(3, 3, () -> {
                made.incrementAndGet();
                return new InPlaceChunkRegenerator.Replacement(terrain, null);
            }));
        }
        assertEquals(0, made.get());

        assertSame(terrain, blocks.getValue().get());
    }

    @Test
    public void aChunkIsHeldByTheTicketsOfThePlugin() {
        NativeSavedChunkRequest request = mock(NativeSavedChunkRequest.class);
        when(tickets.requestSaved(2, 3)).thenReturn(request);
        when(request.chunk()).thenReturn(CompletableFuture.completedFuture(chunk), CompletableFuture.completedFuture(null));

        RegenerationPass.Held held = regenerator.hold(2, 3);

        assertTrue(held.loaded().join());
        assertFalse(held.loaded().join());
        held.close();
        verify(request).close();
        verifyNoInteractions(world);
    }

    private void apply() {
        regenerator.apply(2, 3, replacementWith(structures), null, install, null);
    }

    private InPlaceChunkRegenerator.Replacement replacementWith(NativeTerrainAccess.ReferencedStructures referenced) {
        InPlaceChunkRegenerator.Replacement replacement = new InPlaceChunkRegenerator.Replacement(terrain, referenced);
        regenerator.content(2, 3, replacement, near);
        return replacement;
    }

    private MockedStatic<INMS> nms() {
        MockedStatic<INMS> nms = mockStatic(INMS.class);
        nms.when(INMS::get).thenReturn(binding);
        return nms;
    }

    private static final class Near implements RegenerationPass.Surroundings<NativeTerrainAccess.ReplacedGround> {
        private final NativeTerrainAccess.ReplacedGround ground = mock(NativeTerrainAccess.ReplacedGround.class);
        private final List<String> calls = new ArrayList<>();

        @Override
        public NativeTerrainAccess.ReplacedGround at(int x, int z) {
            calls.add("at " + x + "," + z);
            return ground;
        }

        @Override
        public void within(int x, int z, Runnable work) {
            calls.add("within " + x + "," + z);
            work.run();
        }
    }
}
