package art.arcane.iris.testsupport;

import art.arcane.iris.platform.bukkit.BukkitWorld;
import art.arcane.iris.generation.runtime.IrisWorld;
import org.bukkit.World;

import static org.mockito.Mockito.when;

/**
 * Binds a mocked Iris world to a Bukkit world the way a loaded world is bound, so the Bukkit world binding resolves it
 * without a stub.
 */
public final class BukkitWorlds {
    private BukkitWorlds() {
    }

    public static void bind(IrisWorld mockedWorld, World world) {
        when(mockedWorld.hasPlatformWorld()).thenReturn(true);
        when(mockedWorld.platformWorld()).thenReturn(new BukkitWorld(world));
    }
}
