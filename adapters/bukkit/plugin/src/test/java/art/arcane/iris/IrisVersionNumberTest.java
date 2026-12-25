package art.arcane.iris;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.Test;

import java.io.InputStream;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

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
}
