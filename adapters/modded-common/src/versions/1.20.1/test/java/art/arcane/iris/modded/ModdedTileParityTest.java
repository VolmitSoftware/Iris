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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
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
        chest.load(((ModdedTileData) tile).nativeData().payload());

        assertNotNull(chest.lootTable);
        assertEquals("minecraft:chests/abandoned_mineshaft", chest.lootTable.toString());
        assertEquals(9124L, chest.lootTableSeed);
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

    @Test
    public void ordinarySpawnerKeepsTheConfiguredMob() throws Exception {
        KMap<String, Object> properties = new KMap<>();
        properties.put("SpawnData", Map.of("entity", Map.of("id", "minecraft:zombie")));
        var tile = ((ModdedTileData) TileData.of(ModdedBlockState.of(Blocks.SPAWNER.defaultBlockState(), null), properties)).nativeData();
        assertEquals("minecraft:zombie", tile.payload().getCompound("SpawnData").getCompound("entity").getString("id"));
    }
}
