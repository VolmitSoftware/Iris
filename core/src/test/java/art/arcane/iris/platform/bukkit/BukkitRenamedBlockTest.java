package art.arcane.iris.platform.bukkit;

import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.ContentGate.BlockResolution;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.testsupport.BukkitTestServer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

public class BukkitRenamedBlockTest {
    private static final List<String> BLOCKS = List.of("minecraft:stone", "minecraft:short_grass", "minecraft:iron_chain");

    @BeforeClass
    public static void installServer() {
        BukkitTestServer.install();
        try (MockedStatic<RegistryUtil> registry = mockStatic(RegistryUtil.class)) {
            registry.when(() -> RegistryUtil.find(Material.class, "grass", "short_grass")).thenReturn(Material.SHORT_GRASS);
            BukkitBlockResolution.getAir();
        }
    }

    @Test
    public void packsMayUseTheNameABlockHadBefore() {
        BukkitRegistries registries = spy(new BukkitRegistries());
        doReturn(BLOCKS).when(registries).blockKeys();
        try (MockedStatic<Bukkit> bukkit = server()) {
            ContentGate gate = new ContentGate(registries, Map.of(), null);

            BlockResolution grass = gate.resolveBlock("grass");
            assertEquals("minecraft:short_grass", grass.state().key());
            assertEquals(BlockResolution.Source.RENAME, grass.source());
            assertEquals("minecraft:iron_chain[axis=x]", gate.resolveBlock("minecraft:chain[axis=x]").state().key());
        }
    }

    @Test
    public void theRegistryItselfOnlyKnowsTheBlocksOfTheServer() {
        BukkitRegistries registries = new BukkitRegistries();
        try (MockedStatic<Bukkit> bukkit = server()) {
            assertEquals("minecraft:stone", registries.block("minecraft:stone").key());
            assertNull(registries.blockOrNull("minecraft:grass"));
            assertSame(registries.air(), registries.block("minecraft:grass"));
        }
    }

    private static MockedStatic<Bukkit> server() {
        MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS);
        bukkit.when(() -> Bukkit.createBlockData(anyString())).thenAnswer(call -> parsed(call.getArgument(0)));
        return bukkit;
    }

    private static BlockData parsed(String state) {
        if (!BLOCKS.contains(ContentGate.baseKey(state))) {
            throw new IllegalArgumentException("Could not parse data: " + state);
        }
        return BukkitTestServer.blockData(state);
    }
}
