package art.arcane.iris.probe;

import java.util.HashMap;
import java.util.List;
import java.util.Map;



/** How the cave stilt probe reads a block name: open or solid, which kind of stilt it can form, and its sheet colour. */
final class CaveStiltBlocks {
    /** Unlisted solids get a stable colour derived from their name. */
    private static final Map<String, Integer> SOLID_COLOURS = solidColours();

    private CaveStiltBlocks() {
    }

    static boolean isOpen(String name) {
        return name.endsWith(":air") || name.endsWith("cave_air") || name.endsWith(":water") || name.endsWith(":lava");
    }

    static String classify(String name) {
        String plain = name.substring(name.indexOf(':') + 1);
        if (plain.endsWith("_ore") || plain.equals("ancient_debris")) {
            return "ore";
        }
        if (plain.equals("mushroom_stem") || plain.endsWith("_mushroom_block") || plain.endsWith("_stem") || plain.endsWith("_hyphae")
                || plain.endsWith("_wart_block") || plain.equals("shroomlight")) {
            return "stem";
        }
        if (plain.endsWith("_log") || plain.endsWith("_wood") || plain.endsWith("_leaves") || plain.equals("hay_block") || plain.endsWith("_mushroom")
                || plain.contains("fungus") || plain.equals("moss_block") || plain.endsWith("_roots")) {
            return "flora";
        }
        return "other";
    }

    static int color(String name) {
        if (isOpen(name)) {
            return name.endsWith(":water") ? 0x2f62c8 : name.endsWith(":lava") ? 0xe0600f : 0x16161c;
        }
        String plain = name.substring(name.indexOf(':') + 1);
        if (plain.endsWith("_ore")) {
            return 0xf0d020;
        }
        Integer known = SOLID_COLOURS.get(plain);
        return known != null ? known : 0x404040 | (plain.hashCode() & 0x7f7f7f);
    }

    private static Map<String, Integer> solidColours() {
        Map<String, Integer> colours = new HashMap<>();
        colours.put("mushroom_stem", 0xe8e0c8);
        colours.put("red_mushroom_block", 0xc02020);
        colours.put("brown_mushroom_block", 0x8a6a48);
        for (String rock : List.of("stone", "deepslate", "andesite", "tuff", "diorite", "granite")) {
            colours.put(rock, 0x60606a);
        }
        for (String soil : List.of("dirt", "coarse_dirt", "podzol", "grass_block", "mycelium", "moss_block")) {
            colours.put(soil, 0x5a7040);
        }
        return Map.copyOf(colours);
    }
}
