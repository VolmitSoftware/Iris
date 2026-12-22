package art.arcane.iris;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.InputStream;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.mockStatic;

public class IrisVersionNumberTest {
    @Test
    public void pluginMetadataAndThePlatformReportTheBuildVersion() throws Exception {
        assertEquals(BuildConstants.VERSION, new BukkitPlatform().irisVersion());
        for (String metadata : List.of("/plugin.yml", "/paper-plugin.yml")) {
            try (InputStream stream = getClass().getResourceAsStream(metadata)) {
                assertNotNull(metadata, stream);
                assertEquals(metadata, BuildConstants.VERSION, new PluginDescriptionFile(stream).getVersion());
            }
        }
    }

    @Test
    public void supportedMinecraftVersionsRetainTheirEngineNumbers() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getVersion).thenReturn("26.1.2-74-ver/26.1.2@e4e17fc (MC: 26.1.2)");
            assertEquals(2612, IrisRuntime.minecraftVersion());
            bukkit.when(Bukkit::getVersion).thenReturn("26.1.2-8-ver/26.1.x@62dc0f2 (MC: 26.1.2)");
            assertEquals(2612, IrisRuntime.minecraftVersion());
            bukkit.when(Bukkit::getVersion).thenReturn("26.2-133 (MC: 26.2)");
            assertEquals(262, IrisRuntime.minecraftVersion());
            bukkit.when(Bukkit::getVersion).thenReturn("26.3-169 (MC: 26.3)");
            assertEquals(263, IrisRuntime.minecraftVersion());
        }
    }
}
