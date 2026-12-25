package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.DataVersion;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VanillaDataTest {
    @Test
    public void everyExportVersionHasItsVanillaFiles() {
        for (DataVersion version : WorldgenExportTargets.SUPPORTED) {
            VanillaData vanilla = VanillaData.bundled(version);

            assertTrue(version.getVersion(), vanilla.read("data/minecraft/worldgen/biome/plains.json").orElseThrow().has("temperature"));
            assertEquals(version.getVersion(), "minecraft:jigsaw",
                    vanilla.read("data/minecraft/worldgen/structure/village_plains.json").orElseThrow().get("type").getAsString());
            assertTrue(version.getVersion(), vanilla.list("data/minecraft/tags/worldgen/biome/")
                    .contains("data/minecraft/tags/worldgen/biome/has_structure/village_plains.json"));
            assertTrue(version.getVersion(), vanilla.blocks().containsAll(Set.of("minecraft:air", "minecraft:stone", "minecraft:decorated_pot")));
            assertFalse(version.getVersion(), vanilla.blocks().contains("minecraft:item_frame"));
        }
    }

    @Test
    public void blocksFollowTheVersion() {
        assertFalse(VanillaData.bundled(DataVersion.V26_3).blocks().contains("minecraft:icicle"));
        assertTrue(VanillaData.bundled(DataVersion.V26_4).blocks().contains("minecraft:icicle"));
        assertEquals(Set.of("minecraft:dirt", "minecraft:stone"), new VanillaData(Map.of(VanillaData.BLOCKS, "dirt\nstone")).blocks());
        assertEquals(Set.of(), new VanillaData(Map.of()).blocks());
    }

    @Test
    public void listsOnlyTheFilesBelowAFolder() {
        VanillaData vanilla = new VanillaData(Map.of("data/minecraft/worldgen/structure/b.json", "{}",
                "data/minecraft/worldgen/structure/a/c.json", "{}", "data/minecraft/worldgen/structure_set/a.json", "{}"));

        assertEquals(List.of("data/minecraft/worldgen/structure/a/c.json", "data/minecraft/worldgen/structure/b.json"),
                vanilla.list("data/minecraft/worldgen/structure/"));
        assertEquals(List.of(), vanilla.list("data/minecraft/worldgen/biome/"));
        assertEquals(Optional.empty(), vanilla.read("data/minecraft/worldgen/structure/d.json"));
    }
}
