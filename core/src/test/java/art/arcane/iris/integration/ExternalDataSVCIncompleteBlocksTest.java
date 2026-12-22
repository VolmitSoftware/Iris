package art.arcane.iris.integration;

import art.arcane.iris.integration.data.DataType;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class ExternalDataSVCIncompleteBlocksTest {
    private static final Identifier LOG = Identifier.fromString("example:log");
    private static final Identifier STONE = Identifier.fromString("example:stone");
    private final PluginManager plugins = mock(PluginManager.class);
    private final ExternalDataSVC service = new ExternalDataSVC();
    private MockedStatic<Bukkit> bukkit;

    @Before
    public void server() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
    }

    @After
    public void close() {
        bukkit.close();
    }

    @Test
    public void aProviderThatCannotListItsBlocksIsNamed() {
        ExternalDataProvider broken = provider("BrokenBlocks", LOG);
        doThrow(new IllegalStateException("Content is still loading")).when(broken).getTypes(DataType.BLOCK);
        service.registerProvider(broken);
        service.registerProvider(provider("ReadyBlocks", STONE));

        assertEquals(Set.of("example:stone", "readyblocks:example/stone"), listed());
        assertEquals(List.of("brokenblocks"), service.incompleteBlockProviders());

        doReturn(List.of(LOG)).when(broken).getTypes(DataType.BLOCK);
        assertEquals(Set.of("example:stone", "readyblocks:example/stone", "example:log", "brokenblocks:example/log"), listed());
        assertEquals(List.of(), service.incompleteBlockProviders());
    }

    @Test
    public void aProviderThatCannotDescribeOneBlockIsNamed() {
        ExternalDataProvider provider = provider("PartBlocks", LOG, STONE);
        when(provider.getBlockProperties(LOG)).thenThrow(new IllegalStateException("No state"));
        service.registerProvider(provider);

        assertEquals(Set.of("example:stone", "partblocks:example/stone"), listed());
        assertEquals(List.of("partblocks"), service.incompleteBlockProviders());
    }

    @Test
    public void aSharedShortIdLeavesBothProvidersComplete() {
        service.registerProvider(provider("FirstBlocks", LOG));
        service.registerProvider(provider("SecondBlocks", LOG));

        assertEquals(Set.of("firstblocks:example/log", "secondblocks:example/log"), listed());
        assertEquals(List.of(), service.incompleteBlockProviders());
    }

    @Test
    public void installedPluginsWithoutTheirBlocksAreNamed() {
        install("ItemsAdder", true);
        install("CraftEngine", false);
        install("EcoItems", false);
        ExternalDataProvider loading = provider("LoadingBlocks", LOG);
        when(loading.isReady()).thenReturn(false);
        service.registerProvider(loading);
        ExternalDataProvider failing = provider("FailingBlocks", STONE);
        doThrow(new IllegalStateException("No API")).when(failing).init();
        service.registerProvider(failing);
        ExternalDataProvider absent = provider("AbsentBlocks", STONE);
        when(absent.getPlugin()).thenReturn(null);
        when(absent.isReady()).thenReturn(false);
        service.registerProvider(absent);

        assertEquals(List.of("craftengine", "failingblocks", "itemsadder", "loadingblocks"), service.incompleteBlockProviders());
    }

    private Set<String> listed() {
        return service.getAllBlockProperties().stream().map(block -> block.getA().toString()).collect(Collectors.toSet());
    }

    private Plugin install(String name, boolean enabled) {
        Plugin plugin = mock(Plugin.class);
        when(plugin.isEnabled()).thenReturn(enabled);
        when(plugins.getPlugin(name)).thenReturn(plugin);
        return plugin;
    }

    private ExternalDataProvider provider(String pluginId, Identifier... blocks) {
        Plugin plugin = install(pluginId, true);
        ExternalDataProvider provider = mock(ExternalDataProvider.class);
        when(provider.getPluginId()).thenReturn(pluginId);
        when(provider.getPlugin()).thenReturn(plugin);
        when(provider.isReady()).thenReturn(true);
        when(provider.getTypes(DataType.BLOCK)).thenReturn(List.of(blocks));
        for (Identifier block : blocks) {
            when(provider.isValidProvider(eq(block), any())).thenReturn(true);
            when(provider.getBlockProperties(block)).thenReturn(List.of());
        }
        return provider;
    }
}
