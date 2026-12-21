package art.arcane.iris.platform.bukkit;

import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.NamespacedKey;
import org.bukkit.generator.WorldInfo;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class BukkitWorldBindingTest {
    @Test
    public void bindingKeepsTheChosenDimensionDirectoryOnlyForItsOwnWorld() {
        WorldInfo info = mock(WorldInfo.class);
        NamespacedKey key = new NamespacedKey("iris", "preview");
        File level = new File("world_iris_preview");
        File dimension = IrisWorldStorage.dimensionRoot(level, key);
        IrisWorld selected = IrisWorld.builder().platformIdentity(key.toString()).worldFolder(dimension).build();
        try (var keys = mockStatic(WorldIdentity.class);
             var storage = mockStatic(IrisWorldStorage.class)) {
            keys.when(() -> WorldIdentity.key(info)).thenReturn(key);
            storage.when(() -> IrisWorldStorage.dimensionRoot(info)).thenReturn(level);

            assertEquals(dimension, BukkitWorldBinding.bind(selected, info).worldFolder());
            assertEquals(level, BukkitWorldBinding.bind(IrisWorld.builder().build(), info).worldFolder());
            selected.platformIdentity("iris:other");
            assertEquals(level, BukkitWorldBinding.bind(selected, info).worldFolder());
        }
    }
}
