package art.arcane.iris.platform.bukkit;

import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class BukkitRegistriesNativeKeyTest {
    @Test
    public void keysOutsideTheBukkitApiComeFromTheServerRegistries() {
        INMSBinding binding = mock(INMSBinding.class);
        when(binding.getRegistryKeys(anyString())).thenAnswer(call -> new KList<>("key:" + call.getArgument(0)));
        when(binding.getTagKeys(anyString())).thenAnswer(call -> new KList<>("tag:" + call.getArgument(0)));
        BukkitRegistries registries = new BukkitRegistries();
        try (MockedStatic<INMS> nativeAccess = mockStatic(INMS.class)) {
            nativeAccess.when(INMS::get).thenReturn(binding);
            assertEquals(List.of("key:loot_table"), registries.lootTableKeys());
            assertEquals(List.of("key:worldgen/placed_feature"), registries.placedFeatureKeys());
            assertEquals(List.of("key:dimension_type"), registries.dimensionTypeKeys());
            assertEquals(List.of("key:attribute"), registries.attributeKeys());
            assertEquals(List.of("key:particle_type"), registries.particleKeys());
            assertEquals(List.of("key:sound_event"), registries.soundKeys());
            assertEquals(List.of("tag:block"), registries.blockTagKeys());
            assertEquals(List.of("tag:worldgen/biome"), registries.biomeTagKeys());
        }
    }
}
