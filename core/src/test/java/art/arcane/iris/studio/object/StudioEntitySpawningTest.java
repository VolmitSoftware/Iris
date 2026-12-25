package art.arcane.iris.studio.object;

import art.arcane.iris.configuration.IrisSettings;
import org.junit.Test;


import static org.junit.Assert.assertTrue;

public class StudioEntitySpawningTest {
    @Test
    public void studioEntitySpawningDefaultsToEnabled() {
        assertTrue(new IrisSettings.IrisSettingsStudio().isEntitySpawning());
    }
}
