package art.arcane.iris.probe;

import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.pack.schema.RegistryCatalog;
import art.arcane.iris.platform.bukkit.BukkitRegistries;
import art.arcane.iris.platform.bukkit.BukkitStructureHooks;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeRegistryAccess;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeTerrainAccessImpl;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.world.level.storage.loot.LootTable;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

public final class NativeRegistryCatalogTest {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    @Test
    public void bukkitAndModdedReadsWriteTheSameVanillaCatalog() throws Exception {
        try (HeadlessNativeRegistries loaded = HeadlessNativeRegistries.load(Map.of())) {
            RegistryAccess.Frozen registries = withLootTables(loaded);
            IrisPlatform headless = modded(registries);
            JsonObject modded = json(headless);

            assertEquals(modded, bukkit(registries, headless.registries()));
            assertEquals("[\"x\",\"y\",\"z\"]", modded.getAsJsonObject("block").getAsJsonObject("minecraft:oak_log").get("axis").toString());
            for (Map.Entry<String, JsonElement> registry : modded.entrySet()) {
                List<String> ids = new ArrayList<>();
                if (registry.getValue().isJsonObject()) {
                    ids.addAll(registry.getValue().getAsJsonObject().keySet());
                } else {
                    registry.getValue().getAsJsonArray().forEach(id -> ids.add(id.getAsString()));
                }
                assertTrue(registry.getKey(), !ids.isEmpty() && ids.stream().allMatch(id -> id.startsWith("minecraft:")));
                assertEquals(registry.getKey(), ids.stream().sorted().distinct().toList(), ids);
            }
        }
    }

    private static JsonObject json(IrisPlatform platform) {
        return new Gson().toJsonTree(RegistryCatalog.read(platform).contents()).getAsJsonObject();
    }

    private static RegistryAccess.Frozen withLootTables(HeadlessNativeRegistries loaded) {
        FileToIdConverter files = FileToIdConverter.registry(Registries.LOOT_TABLE);
        MappedRegistry<LootTable> tables = new MappedRegistry<>(Registries.LOOT_TABLE, Lifecycle.stable());
        for (Identifier file : files.listMatchingResources(loaded.resources()).keySet()) {
            tables.register(ResourceKey.create(Registries.LOOT_TABLE, files.fileToId(file)),
                    LootTable.lootTable().build(), RegistrationInfo.BUILT_IN);
        }
        tables.bindTags(Map.of());
        tables.freeze();
        List<Registry<?>> all = new ArrayList<>(List.of(tables));
        loaded.registries().registries().forEach(entry -> all.add(entry.value()));
        return new RegistryAccess.ImmutableRegistryAccess(all).freeze();
    }

    private static IrisPlatform platform(PlatformRegistries registries, PlatformStructureHooks structures) {
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        when(platform.structureHooks()).thenReturn(structures);
        return platform;
    }

    private static IrisPlatform modded(RegistryAccess.Frozen registries) {
        NativeRegistryAccess access = new NativeRegistryAccess(new NativeRegistryAccess.Configuration(
                () -> registries, () -> registries, message -> {
                    throw new AssertionError(message);
                }));
        PlatformRegistries headless = spy(new HeadlessNativePlatform(new File("unused-native-platform"), () -> registries));
        doReturn(access.lootTableKeys()).when(headless).lootTableKeys();
        PlatformStructureHooks structures = mock(PlatformStructureHooks.class);
        when(structures.structureSetKeys()).thenReturn(access.registryKeys("worldgen/structure_set"));
        when(structures.templatePoolKeys()).thenReturn(access.registryKeys("worldgen/template_pool"));
        return platform(headless, structures);
    }

    private static JsonObject bukkit(RegistryAccess.Frozen registries, PlatformRegistries headless) {
        CraftServer server = mock(CraftServer.class);
        DedicatedServer nativeServer = mock(DedicatedServer.class);
        DedicatedPlayerList players = mock(DedicatedPlayerList.class);
        when(server.getServer()).thenReturn(nativeServer);
        when(server.getHandle()).thenReturn(players);
        when(players.getServer()).thenReturn(nativeServer);
        when(nativeServer.registryAccess()).thenReturn(registries);
        when(nativeServer.reloadableRegistries()).thenReturn(new ReloadableServerRegistries.Holder(registries));
        IrisServices.register(ExternalDataSVC.class, new ExternalDataSVC());
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class); MockedStatic<INMS> nms = mockStatic(INMS.class)) {
            bukkit.when(Bukkit::getServer).thenReturn(server);
            NativeTerrainAccessImpl terrain = new NativeTerrainAccessImpl();
            INMSBinding binding = mock(INMSBinding.class);
            when(binding.getBlockProperties()).thenAnswer(call -> terrain.getBlockProperties());
            when(binding.getStructureKeys()).thenAnswer(call -> terrain.getStructureKeys());
            when(binding.getStructureSetKeys()).thenAnswer(call -> terrain.getStructureSetKeys());
            when(binding.getTemplatePoolKeys()).thenAnswer(call -> terrain.getTemplatePoolKeys());
            when(binding.getRegistryKeys(anyString())).thenAnswer(call -> terrain.getRegistryKeys(call.getArgument(0)));
            when(binding.getTagKeys(anyString())).thenAnswer(call -> terrain.getTagKeys(call.getArgument(0)));
            nms.when(INMS::get).thenReturn(binding);
            // Bukkit binds these two constants to the first registry scope of the test JVM.
            PlatformRegistries paper = spy(new BukkitRegistries());
            doReturn(headless.biomeKeys()).when(paper).biomeKeys();
            doReturn(headless.enchantmentKeys()).when(paper).enchantmentKeys();
            return json(platform(paper, new BukkitStructureHooks()));
        } finally {
            IrisServices.remove(ExternalDataSVC.class);
        }
    }
}
