package art.arcane.iris.modded;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.MinecraftLootTable;
import art.arcane.volmlib.nativelib.minecraft26_2.land.GameRegistries;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeContainerLoot;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ModdedKeptLootTest {
    private static RegistryAccess registries;

    @BeforeClass
    public static void loadTheGame() {
        registries = GameRegistries.load().access();
    }

    @Test
    public void theGameReadsEveryKindOfEntry() {
        IrisLoot sword = new IrisLoot().setType("diamond_sword").setMinDurability(0.2).setMaxDurability(0.8).setRarity(9)
                .setDisplayName("&6Old Sword").setLore(new KList<>("&7Lost at sea")).setUnbreakable(true).setCustomModel(7)
                .setEnchantments(new KList<>(new IrisEnchantment().setEnchantment("minecraft:sharpness").setMinLevel(1).setMaxLevel(3).setChance(0.5)));
        IrisLootTable table = new IrisLootTable();
        table.setLoadKey("homes/kitchen");
        table.setMaxTries(3);
        table.setLoot(new KList<>(sword, new IrisLoot().setType("bread").setMinAmount(2).setMaxAmount(6)));

        JsonObject json = DataVersion.forMinecraftVersion(SharedConstants.getCurrentVersion().name()).get().fixLootTable(
                MinecraftLootTable.write(table, item -> BuiltInRegistries.ITEM.containsKey(Identifier.parse(item))));

        LootTable read = LootTable.DIRECT_CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json)
                .getOrThrow(message -> new AssertionError(message + " in " + json));
        String written = LootTable.DIRECT_CODEC.encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), read)
                .getOrThrow().toString();
        for (String part : new String[]{"diamond_sword", "set_damage", "Old Sword", "Lost at sea", "unbreakable", "custom_model_data",
                "sharpness", "random_chance", "set_count", "minecraft:empty"}) {
            assertTrue(part + " is missing in " + written, written.contains(part));
        }
    }

    @Test
    public void onlyAnEmptyContainerKeepsATableTheServerKnows() {
        ChestBlockEntity chest = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());

        assertFalse(loot(chest, false).keep("iris:overworld/homes/kitchen", 41L));
        assertNull(chest.getLootTable());
        assertTrue(loot(chest, true).keep("iris:overworld/homes/kitchen", 41L));
        assertEquals("iris:overworld/homes/kitchen", chest.getLootTable().identifier().toString());
        assertEquals(41L, chest.getLootTableSeed());

        ChestBlockEntity used = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()) {
            @Override
            public boolean isEmpty() {
                return false;
            }
        };
        assertFalse(loot(used, true).keep("iris:overworld/homes/kitchen", 41L));
        assertNull(used.getLootTable());
    }

    private static NativeContainerLoot loot(ChestBlockEntity chest, boolean known) {
        MappedRegistry<LootTable> tables = new MappedRegistry<>(Registries.LOOT_TABLE, Lifecycle.stable());
        if (known) {
            tables.register(ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse("iris:overworld/homes/kitchen")),
                    LootTable.EMPTY, RegistrationInfo.BUILT_IN);
        }
        tables.freeze();
        MinecraftServer server = mock(MinecraftServer.class);
        when(server.reloadableRegistries()).thenReturn(new ReloadableServerRegistries.Holder(
                new RegistryAccess.ImmutableRegistryAccess(List.of(tables)).freeze()));
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        when(level.getBlockEntity(BlockPos.ZERO)).thenReturn(chest);
        NativeWorld world = mock(NativeWorld.class);
        NativeBlockState state = mock(NativeBlockState.class);
        when(world.nativeHandle()).thenReturn(level);
        when(state.nativeHandle()).thenReturn(chest.getBlockState());
        return new NativeContainerLoot(new NativeContainerLoot.Target(world, new NativeBlockPoint(0, 0, 0), state));
    }
}
