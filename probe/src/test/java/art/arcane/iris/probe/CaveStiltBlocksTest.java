package art.arcane.iris.probe;

import org.junit.Test;

import java.util.List;
import java.util.StringJoiner;

import static org.junit.Assert.assertEquals;

public class CaveStiltBlocksTest {
    private static final List<String> NAMES = List.of(
            "minecraft:air", "minecraft:cave_air", "minecraft:water", "minecraft:lava", "minecraft:iron_ore",
            "minecraft:deepslate_gold_ore", "minecraft:mushroom_stem", "minecraft:red_mushroom_block",
            "minecraft:brown_mushroom_block", "minecraft:stone", "minecraft:deepslate", "minecraft:andesite",
            "minecraft:tuff", "minecraft:diorite", "minecraft:granite", "minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:podzol", "minecraft:grass_block", "minecraft:mycelium", "minecraft:moss_block",
            "minecraft:obsidian", "custom:basalt_pillar", "stone");

    @Test
    public void sheetColoursKeepTheirValues() {
        StringJoiner colours = new StringJoiner(" ");
        for (String name : NAMES) {
            colours.add(name + "=" + Integer.toHexString(CaveStiltBlocks.color(name)));
        }

        assertEquals("minecraft:air=16161c minecraft:cave_air=16161c minecraft:water=2f62c8 minecraft:lava=e0600f minecraft:iron_ore=f0d020 minecraft:deepslate_gold_ore=f0d020 minecraft:mushroom_stem=e8e0c8 minecraft:red_mushroom_block=c02020 minecraft:brown_mushroom_block=8a6a48 minecraft:stone=60606a minecraft:deepslate=60606a minecraft:andesite=60606a minecraft:tuff=60606a minecraft:diorite=60606a minecraft:granite=60606a minecraft:dirt=5a7040 minecraft:coarse_dirt=5a7040 minecraft:podzol=5a7040 minecraft:grass_block=5a7040 minecraft:mycelium=5a7040 minecraft:moss_block=5a7040 minecraft:obsidian=79625b custom:basalt_pillar=785954 stone=60606a", colours.toString());
    }
}
