package art.arcane.iris.platform.generation;

import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.testsupport.FakeScheduler;
import art.arcane.iris.generation.runtime.IrisWorld;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;

import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BukkitChunkGeneratorFactoryTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void everyGeneratorItCreatesWatchesItsPackAndListensForItsWorld() throws Exception {
        VolmitPlugin plugin = mock(VolmitPlugin.class);
        IrisWorld world = mock(IrisWorld.class);
        when(world.identity()).thenReturn("iris:created");
        when(world.name()).thenReturn("created");

        BukkitChunkGenerator generator = new BukkitChunkGeneratorFactory(plugin, new FakeScheduler())
                .create(world, false, temporaryFolder.getRoot(), "overworld", null);

        verify(plugin).registerListener(generator);
        Field packWatcher = BukkitChunkGenerator.class.getDeclaredField("folder");
        packWatcher.setAccessible(true);
        assertNotNull("The generator does not watch its pack for hotloads", packWatcher.get(generator));
    }
}
