package art.arcane.iris.integration;

import art.arcane.iris.Iris;
import art.arcane.volmlib.util.bukkit.papi.PlaceholderRegistration;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisPapiLifecycleTest {
    @Test
    public void lateEnableRegistersOnceAndReattachesAfterDisable() {
        Iris iris = plugin();
        PlaceholderApiHookup hookup = new PlaceholderApiHookup(iris, () -> null);
        Plugin placeholders = namedPlugin("PlaceholderAPI");
        PluginManager plugins = mock(PluginManager.class);

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<HandlerList> handlers = mockStatic(HandlerList.class);
             MockedStatic<PlaceholderRegistration> availability = mockStatic(PlaceholderRegistration.class);
             MockedStatic<IrisPapiInstaller> installer = mockStatic(IrisPapiInstaller.class);
             MockedConstruction<PlaceholderRegistration> registrations = mockConstruction(PlaceholderRegistration.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            availability.when(PlaceholderRegistration::isPlaceholderApiEnabled).thenReturn(true);
            installer.when(() -> IrisPapiInstaller.install(any(), any(), any())).thenReturn(true);

            hookup.activate();
            hookup.onPluginEnabled(placeholders);
            assertEquals(1, registrations.constructed().size());
            verify(plugins).registerEvents(any(IrisPapiListener.class), eq(iris));

            hookup.onPluginDisabled(namedPlugin("Unrelated"));
            verify(registrations.constructed().getFirst(), never()).unregister();

            hookup.onPluginDisabled(placeholders);
            verify(registrations.constructed().getFirst()).unregister();
            handlers.verify(() -> HandlerList.unregisterAll(any(IrisPapiListener.class)));

            hookup.onPluginEnabled(placeholders);
            assertEquals(2, registrations.constructed().size());
            verify(plugins, times(2)).registerEvents(any(IrisPapiListener.class), eq(iris));
        }
    }

    @Test
    public void enableEventsCannotRegisterBeforeIrisIsReadyOrDuringShutdown() {
        PlaceholderApiHookup hookup = new PlaceholderApiHookup(plugin(), () -> null);

        try (MockedStatic<Bukkit> _ = mockStatic(Bukkit.class);
             MockedStatic<IrisPapiInstaller> installer = mockStatic(IrisPapiInstaller.class)) {
            hookup.onPluginEnabled(namedPlugin("PlaceholderAPI"));
            hookup.deactivate();
            hookup.onPluginEnabled(namedPlugin("PlaceholderAPI"));
            installer.verifyNoInteractions();
        }
    }

    @Test
    public void unrelatedEnableEventsDoNotRegisterPlaceholders() {
        PlaceholderApiHookup hookup = new PlaceholderApiHookup(plugin(), () -> null);

        try (MockedStatic<Bukkit> _ = mockStatic(Bukkit.class);
             MockedStatic<PlaceholderRegistration> availability = mockStatic(PlaceholderRegistration.class);
             MockedStatic<IrisPapiInstaller> installer = mockStatic(IrisPapiInstaller.class)) {
            hookup.activate();
            availability.when(PlaceholderRegistration::isPlaceholderApiEnabled).thenReturn(true);
            hookup.onPluginEnabled(namedPlugin("Unrelated"));
            installer.verifyNoInteractions();
        }
    }

    private static Iris plugin() {
        Iris iris = mock(Iris.class);
        when(iris.getLogger()).thenReturn(Logger.getAnonymousLogger());
        return iris;
    }

    private static Plugin namedPlugin(String name) {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn(name);
        return plugin;
    }
}
