package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import net.minecraft.server.level.ServerLevel;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import static org.mockito.Mockito.mock;

import static org.mockito.Mockito.when;

public class NativeStructureOperationsTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void platformWorldMaximumHeightIsExclusive() {
        ServerLevel level = mock(ServerLevel.class);
        when(level.getMinY()).thenReturn(-64);
        when(level.getHeight()).thenReturn(384);
        ModdedPlatformWorld world = new ModdedPlatformWorld(level);
        assertEquals(320, world.maxHeight());
        when(level.getMinY()).thenReturn(0);
        assertEquals(384, world.maxHeight());
    }

    @Test
    public void structureRegistryHooksRejectUnavailableServer() {
        NativeStructureOperations hooks = new NativeStructureOperations(() -> null);

        IllegalStateException structureKeys = assertThrows(
                IllegalStateException.class, hooks::structureKeys);
        IllegalStateException jigsawStructureKeys = assertThrows(
                IllegalStateException.class, hooks::jigsawStructureKeys);
        IllegalStateException templatePoolKeys = assertThrows(
                IllegalStateException.class, hooks::templatePoolKeys);
        IllegalStateException jigsawMetadata = assertThrows(
                IllegalStateException.class, () -> hooks.jigsawSourceMetadata("minecraft:village"));
        IllegalStateException templatePoolSpan = assertThrows(
                IllegalStateException.class,
                () -> hooks.templatePoolHorizontalSpan("minecraft:village/plains/town_centers"));
        IllegalStateException structureSetKeys = assertThrows(
                IllegalStateException.class, hooks::structureSetKeys);
        IllegalStateException structureBiomeKeys = assertThrows(
                IllegalStateException.class, () -> hooks.structureBiomeKeys("minecraft:village"));

        assertTrue(structureKeys.getMessage().contains("before the Minecraft server is available"));
        assertTrue(jigsawStructureKeys.getMessage().contains("before the Minecraft server is available"));
        assertTrue(templatePoolKeys.getMessage().contains("before the Minecraft server is available"));
        assertTrue(jigsawMetadata.getMessage().contains("before the Minecraft server is available"));
        assertTrue(templatePoolSpan.getMessage().contains("before the Minecraft server is available"));
        assertTrue(structureSetKeys.getMessage().contains("before the Minecraft server is available"));
        assertTrue(structureBiomeKeys.getMessage().contains("before the Minecraft server is available"));
    }

    @Test
    public void structureReachabilityHooksRejectUnavailableLevel() {
        NativeStructureOperations hooks = new NativeStructureOperations(() -> null);

        IllegalStateException reachable = assertThrows(
                IllegalStateException.class, () -> hooks.reachableStructureKeys(null));
        IllegalStateException possibleBiomes = assertThrows(
                IllegalStateException.class, () -> hooks.possibleBiomeKeys(null));

        assertTrue(reachable.getMessage().contains("without a bound modded ServerLevel"));
        assertTrue(possibleBiomes.getMessage().contains("without a bound modded ServerLevel"));
    }

    @Test
    public void structureRegistryHooksPreserveServerSupplierFailure() {
        IllegalStateException cause = new IllegalStateException("server supplier failed");
        NativeStructureOperations hooks = new NativeStructureOperations(() -> {
            throw cause;
        });

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, hooks::structureKeys);

        assertTrue(failure.getMessage().contains("access the Minecraft server"));
        assertEquals(cause, failure.getCause());
    }
}
