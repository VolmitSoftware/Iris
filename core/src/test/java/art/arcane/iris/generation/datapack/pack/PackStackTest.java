package art.arcane.iris.generation.datapack.pack;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackStackTest {
    private static final String NOISE = "worldgen/noise";

    @Test
    public void theHighestPackWins() {
        PackStack stack = new PackStack(List.of(
                pack("low", 129, PackFilter.NONE, "data/minecraft/worldgen/noise/ridge.json", "1",
                        "data/minecraft/worldgen/noise/shift.json", "2"),
                pack("high", 129, PackFilter.NONE, "data/minecraft/worldgen/noise/ridge.json", "3")));

        assertEquals(3, stack.get(NOISE, "ridge").json().asInt());
        assertEquals("high/data/minecraft/worldgen/noise/ridge.json", stack.get(NOISE, "minecraft:ridge").origin());
        assertEquals(2, stack.get(NOISE, "minecraft:shift").json().asInt());
        assertNull(stack.find(NOISE, "minecraft:none"));
        assertEquals(Set.of("minecraft:ridge", "minecraft:shift"), stack.ids(NOISE));
    }

    @Test
    public void aFilterHidesLowerPacksButNotItsOwn() {
        PackFilter filter = PackMeta.read("high", """
                {"pack": {"min_format": 129, "max_format": 129}, "filter": {"block": [{"namespace": "minecraft", "path": "noise/s"}]}}
                """).filter();
        PackStack stack = new PackStack(List.of(
                pack("low", 129, PackFilter.NONE, "data/minecraft/worldgen/noise/ridge.json", "1",
                        "data/minecraft/worldgen/noise/shift.json", "2", "data/minecraft/worldgen/noise/spaghetti.json", "2"),
                pack("high", 129, filter, "data/minecraft/worldgen/noise/spaghetti.json", "3")));

        assertEquals(1, stack.get(NOISE, "ridge").json().asInt());
        assertNull(stack.find(NOISE, "shift"));
        assertEquals(3, stack.get(NOISE, "spaghetti").json().asInt());
        assertEquals(Set.of("minecraft:ridge", "minecraft:spaghetti"), stack.ids(NOISE));
    }

    @Test
    public void olderPacksKeepTheirOldFolders() {
        PackStack stack = new PackStack(List.of(
                pack("old", 107, PackFilter.NONE, "data/minecraft/worldgen/configured_feature/oak.json", "{}",
                        "data/minecraft/worldgen/feature/wrong.json", "{}"),
                pack("new", 129, PackFilter.NONE, "data/minecraft/worldgen/feature/birch.json", "{}",
                        "data/minecraft/worldgen/configured_feature/wrong.json", "{}")));

        assertEquals(Set.of("minecraft:oak", "minecraft:birch"), stack.ids("worldgen/feature"));
        assertNull(stack.find("worldgen/feature", "wrong"));
    }

    @Test
    public void tagsMergeAndReplace() {
        String path = "data/minecraft/tags/worldgen/biome/is_cold.json";
        PackFiles low = pack("low", 129, PackFilter.NONE, path, "{\"values\": [\"plains\", \"#is_ice\"]}",
                "data/minecraft/tags/worldgen/biome/is_ice.json", "{\"values\": [\"ice\"]}");
        PackFiles more = pack("more", 129, PackFilter.NONE, path, "{\"values\": [{\"id\": \"a:b\", \"required\": false}]}");
        PackFiles other = pack("other", 129, PackFilter.NONE, path, "{\"replace\": true, \"values\": [\"desert\"]}");

        assertEquals(List.of("minecraft:plains", "minecraft:ice", "a:b"),
                new ArrayList<>(new PackStack(List.of(low, more)).tag("worldgen/biome", "is_cold")));
        assertEquals(Set.of("minecraft:desert"), new PackStack(List.of(low, more, other)).tag("worldgen/biome", "minecraft:is_cold"));
    }

    @Test
    public void aTagThatNoPackHasIsNamed() {
        PackStack stack = new PackStack(List.of(pack("low", 129, PackFilter.NONE, "data/minecraft/tags/block/none.json", "{\"values\": []}")));
        assertEquals("No pack has the tag minecraft:none of worldgen/biome",
                assertThrows(DatapackException.class, () -> stack.isTagged("worldgen/biome", "none", "a:b")).getMessage());
        assertEquals(Set.of(), stack.tag("block", "none"));
    }

    @Test(timeout = 20_000L)
    public void aTagIsReadOnceHoweverOftenItIsNamed() {
        int length = 40;
        String[] files = new String[2 * length + 2];
        for (int i = 0; i < length; i++) {
            files[2 * i] = "data/a/tags/block/t" + i + ".json";
            files[2 * i + 1] = "{\"values\": [\"#a:t%1$d\", \"b%2$d\", \"#a:t%1$d\"]}".formatted(i + 1, i);
        }
        files[2 * length] = "data/a/tags/block/t" + length + ".json";
        files[2 * length + 1] = "{\"values\": [\"last\"]}";
        List<String> blocks = new ArrayList<>(new PackStack(List.of(pack("low", 129, PackFilter.NONE, files))).tag("block", "a:t0"));
        assertEquals(length + 1, blocks.size());
        assertEquals("minecraft:last", blocks.getFirst());
        assertEquals("minecraft:b0", blocks.getLast());
    }

    @Test
    public void aTagThatContainsItselfIsNamed() {
        PackStack stack = new PackStack(List.of(pack("low", 129, PackFilter.NONE, "data/a/tags/block/one.json", "{\"values\": [\"#a:two\"]}",
                "data/a/tags/block/two.json", "{\"values\": [\"stone\", \"#a:one\"]}")));
        assertEquals("The tag a:one of block contains itself", assertThrows(DatapackException.class, () -> stack.tag("block", "a:one")).getMessage());
    }

    @Test
    public void aHiddenTagIsEmpty() {
        PackFilter filter = PackMeta.read("high", """
                {"pack": {"min_format": 129, "max_format": 129}, "filter": {"block": [{"path": "tags/block/none"}]}}
                """).filter();
        PackStack stack = new PackStack(List.of(pack("low", 129, PackFilter.NONE, "data/minecraft/tags/block/none.json", "{\"values\": [\"a:b\"]}"),
                pack("high", 129, filter)));
        assertEquals(Set.of(), stack.tag("block", "none"));
    }

    @Test
    public void aBrokenFileIsNamed() {
        PackStack stack = new PackStack(List.of(pack("low", 129, PackFilter.NONE, "data/a/worldgen/noise/b.json", "{\"x\": 1")));

        String message = assertThrows(DatapackException.class, () -> stack.find(NOISE, "a:b")).getMessage();
        assertTrue(message, message.startsWith("low/data/a/worldgen/noise/b.json: "));
    }

    static PackFiles pack(String name, int format, PackFilter filter, String... pathsAndTexts) {
        Map<String, byte[]> files = new HashMap<>();
        for (int i = 0; i < pathsAndTexts.length; i += 2) {
            files.put(pathsAndTexts[i], pathsAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return new PackFiles(name, PackFormat.of(format), filter, files);
    }
}
