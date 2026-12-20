package art.arcane.volmlib.nativelib.minecraft26_2.fabric;

import art.arcane.iris.testsupport.AtlasRegistries;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import org.junit.Test;

import java.io.IOException;
import java.util.TreeSet;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class NativeAtlasRegistryTest {
    @Test
    public void snapshotMatchesTheActualVanillaBlockRegistry() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        String version = System.getProperty("iris.atlas.minecraftVersion");
        var expected = AtlasRegistries.read().get(version);
        assertNotNull("Missing VolmitAtlas registry for " + version, expected);
        var actual = new TreeSet<String>();
        for (var id : BuiltInRegistries.BLOCK.keySet()) {
            if (id.getNamespace().equals("minecraft")) {
                actual.add(id.getPath());
            }
        }
        var missing = new TreeSet<>(actual);
        missing.removeAll(expected);
        expected.removeAll(actual);
        assertTrue(version + " registry snapshot needs additions " + missing + " and removals " + expected,
                missing.isEmpty() && expected.isEmpty());
    }
}
