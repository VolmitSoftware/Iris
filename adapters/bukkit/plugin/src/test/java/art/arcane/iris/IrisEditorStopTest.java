package art.arcane.iris;

import art.arcane.volmlib.integration.ReloadAware;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class IrisEditorStopTest {
    private final AtomicInteger closed = new AtomicInteger();
    private Iris plugin;

    @Before
    public void prepare() throws ReflectiveOperationException {
        plugin = mock(Iris.class, CALLS_REAL_METHODS);
        Field runtime = Iris.class.getDeclaredField("runtime");
        runtime.setAccessible(true);
        runtime.set(plugin, mock(IrisPluginRuntime.class));
        doReturn(true).when(plugin).isEnabled();
    }

    @Test
    public void theEditorClosesOnceWhenThePluginStops() {
        plugin.closeOnStop(closed::incrementAndGet);
        plugin.closeOnStop(closed::incrementAndGet);
        assertEquals(0, closed.get());

        plugin.onDisable();
        plugin.onDisable();

        assertEquals(1, closed.get());
    }

    @Test
    public void theEditorClosesBeforeAReload() {
        plugin.closeOnStop(closed::incrementAndGet);

        plugin.commitReload(ReloadAware.PreUnloadReason.HOT_RELOAD);

        assertEquals(1, closed.get());
    }

    @Test
    public void anEditorOpenedWhileThePluginStopsClosesAtOnce() {
        doReturn(false).when(plugin).isEnabled();

        plugin.closeOnStop(closed::incrementAndGet);

        assertEquals(1, closed.get());
    }
}
