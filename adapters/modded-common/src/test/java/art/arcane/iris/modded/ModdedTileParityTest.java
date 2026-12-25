package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTileData;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedBlockState;
import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.util.collection.KMap;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import org.junit.BeforeClass;
import org.junit.Test;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ModdedTileParityTest {
    private static RegistryAccess registries;

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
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
}
