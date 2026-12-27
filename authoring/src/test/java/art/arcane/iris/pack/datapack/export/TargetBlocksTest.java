package art.arcane.iris.pack.datapack.export;

import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class TargetBlocksTest {
    private static final Set<String> NAMES = Set.of("minecraft:stone", "minecraft:short_grass", "minecraft:iron_chain", "minecraft:diorite_slab");

    @Test
    public void aBlockOfTheVersionKeepsItsState() {
        assertEquals(new TargetBlocks.Match("minecraft:diorite_slab", "minecraft:diorite_slab[type=top]", true),
                blocks(Map.of("minecraft:diorite_slab", "stone")).find("minecraft:diorite_slab[type=top]"));
    }

    @Test
    public void aRenamedBlockIsTheSameBlock() {
        assertEquals(new TargetBlocks.Match("minecraft:grass", "minecraft:short_grass", true), blocks(Map.of()).find("minecraft:grass"));
        assertEquals(new TargetBlocks.Match("minecraft:chain", "minecraft:iron_chain[axis=x]", true), blocks(Map.of()).find("minecraft:chain[axis=x]"));
    }

    @Test
    public void aFallbackTakesWhatItCanOfTheStateItReplaces() {
        TargetBlocks blocks = blocks(Map.of("minecraft:calcite_slab", "diorite_slab[waterlogged=false]"));

        assertEquals(new TargetBlocks.Match("minecraft:calcite_slab", "minecraft:diorite_slab[type=top,waterlogged=false]", false),
                blocks.find("minecraft:calcite_slab[axis=x,type=top,waterlogged=true]"));
        assertEquals(new TargetBlocks.Match("minecraft:calcite_slab", "minecraft:diorite_slab[waterlogged=false]", false),
                blocks.find("minecraft:calcite_slab[type=half]"));
    }

    @Test
    public void aFallbackTheVersionLacksIsNone() {
        assertEquals(new TargetBlocks.Match("nexo:marble", null, false), blocks(Map.of("nexo:marble", "calcite_slab")).find("nexo:marble"));
        assertEquals(new TargetBlocks.Match("nexo:slate", null, false), blocks(Map.of()).find("nexo:slate[x=1]"));
    }

    @Test
    public void aFallbackTheVersionLacksHandsOnToItsOwn() {
        assertEquals(new TargetBlocks.Match("minecraft:sulfur_slab", "minecraft:diorite_slab[type=top,waterlogged=false]", false),
                blocks(Map.of("minecraft:sulfur_slab", "calcite_slab[waterlogged=false]", "minecraft:calcite_slab", "diorite_slab"))
                        .find("minecraft:sulfur_slab[type=top,waterlogged=true]"));
        assertEquals(new TargetBlocks.Match("nexo:marble", null, false),
                blocks(Map.of("nexo:marble", "nexo:slate", "nexo:slate", "nexo:marble")).find("nexo:marble"));
    }

    @Test
    public void withoutTheNamesOfTheVersionEveryNameOfMinecraftCounts() {
        TargetBlocks blocks = new TargetBlocks("26.3", Set.of(), Map.of(), Map.of());

        assertEquals(new TargetBlocks.Match("minecraft:anything", "minecraft:anything", true), blocks.find("minecraft:anything"));
        assertEquals(new TargetBlocks.Match("nexo:marble", null, false), blocks.find("nexo:marble"));
    }

    private static TargetBlocks blocks(Map<String, String> fallbacks) {
        return new TargetBlocks("26.3", NAMES, fallbacks, Map.of("minecraft:diorite_slab", List.of(
                new NativeBlockProperty("type", "string", "bottom", List.of("top", "bottom", "double"), null),
                new NativeBlockProperty("waterlogged", "boolean", false, List.of(true, false), null))));
    }
}
