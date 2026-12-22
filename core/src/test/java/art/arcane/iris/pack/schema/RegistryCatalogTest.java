package art.arcane.iris.pack.schema;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;
import art.arcane.volmlib.nativelib.terrain.NativeNumericRange;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RegistryCatalogTest {
    private final IrisPlatform platform = mock(IrisPlatform.class);
    private final PlatformRegistries registries = mock(PlatformRegistries.class);
    private final PlatformStructureHooks structures = mock(PlatformStructureHooks.class);

    private RegistryCatalog read() {
        when(platform.registries()).thenReturn(registries);
        when(platform.structureHooks()).thenReturn(structures);
        return RegistryCatalog.read(platform);
    }

    private static JsonObject json(RegistryCatalog catalog) {
        return new Gson().toJsonTree(catalog.contents()).getAsJsonObject();
    }

    @Test
    public void writesEveryRegistryUnderItsMinecraftName() {
        when(registries.itemKeys()).thenReturn(List.of("a:item"));
        when(registries.entityKeys()).thenReturn(List.of("a:entity"));
        when(registries.potionEffectKeys()).thenReturn(List.of("a:effect"));
        when(registries.attributeKeys()).thenReturn(List.of("a:attribute"));
        when(registries.particleKeys()).thenReturn(List.of("a:particle"));
        when(registries.soundKeys()).thenReturn(List.of("a:sound"));
        when(registries.enchantmentKeys()).thenReturn(List.of("a:enchantment"));
        when(registries.lootTableKeys()).thenReturn(List.of("a:loot"));
        when(registries.dimensionTypeKeys()).thenReturn(List.of("a:dimension"));
        when(registries.biomeKeys()).thenReturn(List.of("a:biome"));
        when(registries.structureKeys()).thenReturn(List.of("a:structure"));
        when(structures.structureSetKeys()).thenReturn(List.of("a:set"));
        when(structures.templatePoolKeys()).thenReturn(List.of("a:pool"));
        when(registries.placedFeatureKeys()).thenReturn(List.of("a:feature"));
        when(registries.blockTagKeys()).thenReturn(List.of("a:block_tag"));
        when(registries.biomeTagKeys()).thenReturn(List.of("a:biome_tag"));

        assertEquals("{\"block\":{},\"item\":[\"a:item\"],\"entity_type\":[\"a:entity\"],\"mob_effect\":[\"a:effect\"],"
                + "\"attribute\":[\"a:attribute\"],\"particle_type\":[\"a:particle\"],\"sound_event\":[\"a:sound\"],"
                + "\"enchantment\":[\"a:enchantment\"],\"loot_table\":[\"a:loot\"],\"dimension_type\":[\"a:dimension\"],"
                + "\"worldgen/biome\":[\"a:biome\"],\"worldgen/structure\":[\"a:structure\"],"
                + "\"worldgen/structure_set\":[\"a:set\"],\"worldgen/template_pool\":[\"a:pool\"],"
                + "\"worldgen/placed_feature\":[\"a:feature\"],\"tags/block\":[\"a:block_tag\"],"
                + "\"tags/worldgen/biome\":[\"a:biome_tag\"]}", json(read()).toString());
    }

    @Test
    public void blocksCarryTheirStatesAsText() {
        Map<String, List<NativeBlockProperty>> blocks = new LinkedHashMap<>();
        blocks.put("minecraft:stone", List.of());
        blocks.put("minecraft:oak_log", List.of(new NativeBlockProperty("axis", "string", "y", List.of("x", "y", "z"), null)));
        blocks.put("craft:chair", List.of(
                new NativeBlockProperty("power", "integer", 0, List.of(0, 1), null),
                new NativeBlockProperty("lit", "boolean", false, List.of(true, false), null),
                new NativeBlockProperty("yaw", "number", 0D, List.of(), new NativeNumericRange(0, 360, false, true))));
        when(registries.blockStateProperties()).thenReturn(blocks);

        assertEquals("{\"craft:chair\":{\"lit\":[\"true\",\"false\"],\"power\":[\"0\",\"1\"],\"yaw\":[]},"
                        + "\"minecraft:oak_log\":{\"axis\":[\"x\",\"y\",\"z\"]},\"minecraft:stone\":{}}",
                json(read()).getAsJsonObject("block").toString());
    }

    @Test
    public void keysAreSortedOnceEachWithoutGaps() {
        when(registries.itemKeys()).thenReturn(Arrays.asList("minecraft:stick", null, "craft:ruby", " ", "minecraft:stick", "minecraft:apple"));

        JsonArray items = json(read()).getAsJsonArray("item");

        assertEquals("[\"craft:ruby\",\"minecraft:apple\",\"minecraft:stick\"]", items.toString());
    }

    @Test
    public void platformsWithoutStructureHooksKeepEmptyLists() {
        when(platform.registries()).thenReturn(registries);

        JsonObject written = json(RegistryCatalog.read(platform));

        assertEquals("[]", written.get("worldgen/structure_set").toString());
        assertEquals("[]", written.get("worldgen/template_pool").toString());
    }

    @Test
    public void readingKeepsNoReferenceToTheListsOfThePlatform() {
        List<String> items = new ArrayList<>(List.of("minecraft:stick"));
        when(registries.itemKeys()).thenReturn(items);
        RegistryCatalog before = read();
        items.add("minecraft:apple");

        assertEquals("[\"minecraft:stick\"]", json(before).get("item").toString());
        assertNotEquals(before, read());
        assertEquals(read(), read());
    }
}
