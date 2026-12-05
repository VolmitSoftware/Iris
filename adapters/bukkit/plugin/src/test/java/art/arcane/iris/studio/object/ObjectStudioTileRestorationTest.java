package art.arcane.iris.studio.object;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.testsupport.BukkitWorlds;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.studio.generation.ObjectStudioGenerator.ChunkTiles;
import art.arcane.iris.studio.generation.ObjectStudioGenerator.PlacedTile;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.world.ChunkLoadEvent;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

public class ObjectStudioTileRestorationTest {
    @Test
    public void restoresGeneratedTileOnlyAfterChunkLoadAndKeepsLaterEdits() {
        Fixture fixture = fixture();
        try (MockedStatic<BukkitTiles> tiles = applicable(fixture)) {
            queue(fixture);

            tiles.verifyNoInteractions();
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), true));
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), false));

            tiles.verify(() -> BukkitTiles.tryApply(fixture.tile(), fixture.block()), times(1));
        }
    }

    @Test
    public void failedRestorationRemainsPendingForTheNextOwnedLoad() {
        Fixture fixture = fixture();
        try (MockedStatic<BukkitTiles> tiles = applicable(fixture)) {
            tiles.when(() -> BukkitTiles.tryApply(fixture.tile(), fixture.block())).thenReturn(false, true);
            queue(fixture);

            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), true));
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), false));
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), false));

            tiles.verify(() -> BukkitTiles.tryApply(fixture.tile(), fixture.block()), times(2));
        }
    }

    @Test
    public void retriesOnlyUnrestoredTilesAfterPartialFailure() {
        Fixture fixture = fixture();
        TileData second = mock(TileData.class);
        Block secondBlock = mock(Block.class);
        BlockData secondState = mock(BlockData.class);
        when(fixture.chunk().getBlock(15, 161, 1)).thenReturn(secondBlock);
        when(secondBlock.getBlockData()).thenReturn(secondState);
        try (MockedStatic<BukkitTiles> tiles = applicable(fixture)) {
            tiles.when(() -> BukkitTiles.isApplicable(second, secondState)).thenReturn(true);
            tiles.when(() -> BukkitTiles.tryApply(second, secondBlock)).thenReturn(false, true);
            BukkitWorlds.bind(fixture.irisWorld(), fixture.world());
            fixture.service().queueTiles(fixture.engine(), new ChunkTiles(-2, 3, List.of(
                    new PlacedTile(14, 161, 1, fixture.tile()), new PlacedTile(15, 161, 1, second))));

            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), true));
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), false));
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), false));

            tiles.verify(() -> BukkitTiles.tryApply(fixture.tile(), fixture.block()), times(1));
            tiles.verify(() -> BukkitTiles.tryApply(second, secondBlock), times(2));
        }
    }

    @Test
    public void worldUnregistrationDiscardsPendingTiles() {
        Fixture fixture = fixture();
        try (MockedStatic<BukkitTiles> tiles = applicable(fixture)) {
            queue(fixture);

            fixture.service().unregister(fixture.world());
            fixture.service().onChunkLoad(new ChunkLoadEvent(fixture.chunk(), true));

            tiles.verifyNoInteractions();
        }
    }

    private static MockedStatic<BukkitTiles> applicable(Fixture fixture) {
        MockedStatic<BukkitTiles> tiles = mockStatic(BukkitTiles.class);
        tiles.when(() -> BukkitTiles.isApplicable(fixture.tile(), fixture.state())).thenReturn(true);
        tiles.when(() -> BukkitTiles.tryApply(fixture.tile(), fixture.block())).thenReturn(true);
        return tiles;
    }

    private static void queue(Fixture fixture) {
        BukkitWorlds.bind(fixture.irisWorld(), fixture.world());
        fixture.service().queueTiles(fixture.engine(), new ChunkTiles(-2, 3,
                List.of(new PlacedTile(14, 161, 1, fixture.tile()))));
    }

    private static Fixture fixture() {
        ObjectStudioSaveService service = new ObjectStudioSaveService();
        Engine engine = mock(Engine.class);
        EngineTarget target = mock(EngineTarget.class);
        IrisWorld irisWorld = mock(IrisWorld.class);
        when(engine.getTarget()).thenReturn(target);
        when(target.getWorld()).thenReturn(irisWorld);
        World world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.getName()).thenReturn("object-studio");
        Chunk chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(-2);
        when(chunk.getZ()).thenReturn(3);
        Block block = mock(Block.class);
        BlockData state = mock(BlockData.class);
        when(chunk.getBlock(14, 161, 1)).thenReturn(block);
        when(block.getBlockData()).thenReturn(state);
        TileData tile = mock(TileData.class);
        return new Fixture(service, engine, irisWorld, world, chunk, block, state, tile);
    }

    private record Fixture(ObjectStudioSaveService service, Engine engine, IrisWorld irisWorld, World world,
                           Chunk chunk, Block block, BlockData state, TileData tile) {
    }
}
