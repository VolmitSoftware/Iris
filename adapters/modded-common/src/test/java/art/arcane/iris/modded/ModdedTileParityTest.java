package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.minecraft26_2.land.GameRegistries;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTileData;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedBlockState;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldMaintenance;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.util.collection.KMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedTileParityTest {
    private static RegistryAccess registries;

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        registries = GameRegistries.load().access();
        TileData.bindPlatformReader(in -> ModdedTileData.wrap(NativeTileData.read(in)));
        TileData.bindPlatformFactory(ModdedTileData::fromProperties);
    }

    @Test
    public void packTilePropertiesUseTheModdedFactoryAndLoadNatively() throws Exception {
        KMap<String, Object> properties = new KMap<>();
        properties.put("LootTable", "minecraft:chests/abandoned_mineshaft");
        properties.put("LootTableSeed", 9124L);
        TileData tile = TileData.of(ModdedBlockState.of(Blocks.CHEST.defaultBlockState(), null), properties);

        assertTrue(tile instanceof ModdedTileData);
        ChestBlockEntity chest = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
        chest.loadWithComponents(TagValueInput.create(
                ProblemReporter.DISCARDING, registries, ((ModdedTileData) tile).nativeData().payload()));

        assertNotNull(chest.getLootTable());
        assertEquals("minecraft:chests/abandoned_mineshaft", chest.getLootTable().identifier().toString());
        assertEquals(9124L, chest.getLootTableSeed());
        assertTrue(((ModdedTileData) tile).nativeData().isApplicable(Blocks.CHEST.defaultBlockState()));
        assertFalse(((ModdedTileData) tile).nativeData().isApplicable(Blocks.BARREL.defaultBlockState()));
    }

    @Test
    public void onlyTextIsReadAsText() throws Exception {
        KMap<String, Object> properties = new KMap<>();
        properties.put("nbt", Map.of("Command:\"op Eve\",auto:1b,z:\"", "\""));
        NativeTileData tile = ((ModdedTileData) TileData.of(ModdedBlockState.of(Blocks.CHEST.defaultBlockState(), null), properties)).nativeData();

        assertNull(tile.snbt());
        assertFalse(tile.payload().toString(), tile.payload().contains("Command"));
    }

    // It ticks before its data comes, and would keep the empty mob it found then for good.
    @Test
    public void aTrialSpawnerForgetsTheEmptyMobItFoundBeforeItsDataCame() throws Exception {
        BlockPos at = new BlockPos(3, 40, 5);
        BlockState state = Blocks.TRIAL_SPAWNER.defaultBlockState();
        CompoundTag ticked = TagParser.parseCompoundFully("{id: \"minecraft:trial_spawner\", spawn_data: {entity: {}}}");
        BlockEntity standing = BlockEntity.loadStatic(at, state, ticked, registries);
        ServerLevel level = mock(ServerLevel.class);
        when(level.registryAccess()).thenReturn(registries);
        when(level.getBlockState(at)).thenReturn(state);
        when(level.getBlockEntity(at)).thenReturn(standing);
        NativeWorld world = mock(NativeWorld.class);
        when(world.nativeHandle()).thenReturn(level);
        KMap<String, Object> properties = new KMap<>();
        properties.put("normal_config", Map.of("spawn_potentials", List.of(Map.of("weight", 1, "data", Map.of("entity", Map.of("id", "minecraft:zombie"))))));
        TileData tile = TileData.of(ModdedBlockState.of(state, null), properties);

        NativeWorldMaintenance.applyTile(world, new NativeBlockPoint(3, 40, 5), ((ModdedTileData) tile).nativeData());

        ArgumentCaptor<BlockEntity> placed = ArgumentCaptor.forClass(BlockEntity.class);
        verify(level, atLeastOnce()).setBlockEntity(placed.capture());
        CompoundTag saved = placed.getValue().saveWithoutMetadata(registries);
        assertTrue(saved.toString(), saved.getCompoundOrEmpty("normal_config").toString().contains("minecraft:zombie"));
        assertFalse(saved.toString(), saved.contains("spawn_data"));
    }
}
