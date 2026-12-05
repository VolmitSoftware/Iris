package art.arcane.iris;

import art.arcane.iris.world.pregen.PregenApiSink;
import art.arcane.iris.platform.bukkit.api.IrisApiEventService;
import art.arcane.iris.platform.bukkit.api.BukkitTerrainService;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class IrisApiServiceDiscoveryTest {
    @Test
    public void bothApiServicesSatisfyTheServiceLoaderRule() {
        assertTrue(IrisRuntime.isConcreteImplementation(BukkitTerrainService.class, IrisService.class));
        assertTrue(IrisRuntime.isConcreteImplementation(IrisApiEventService.class, IrisService.class));
    }

    @Test
    public void theEventServiceIsTheSinkThePregeneratorLooksUp() {
        assertTrue(PregenApiSink.class.isAssignableFrom(IrisApiEventService.class));
    }
}
