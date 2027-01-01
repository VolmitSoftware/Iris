package art.arcane.iris.modded;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import art.arcane.iris.testsupport.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class ModdedPackMetadataTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void metadataLoadsClientResourcesAndServerDataForCurrentMinecraft() throws IOException {
        try (InputStream resource = ModdedPackMetadataTest.class.getResourceAsStream("/pack.mcmeta")) {
            assertNotNull(resource);
            try (InputStreamReader reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                JsonObject metadata = JsonParser.parseReader(reader).getAsJsonObject();
                PackMetadataSection section = PackMetadataSection.TYPE.fromJson(metadata.getAsJsonObject("pack"));
                assertEquals("Iris client resources and mod data", section.getDescription().getString());
                for (PackType type : PackType.values()) {
                    assertEquals(SharedConstants.getCurrentVersion().getPackVersion(type), section.getPackFormat());
                }
            }
        }
    }
}
