/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.pack;

import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Checks what the blocks of procedural objects hold: loot, spawners, signs and markers. */
final class ProceduralContentsCheck {
    private static final Pattern GAME_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    /** The game takes a name without a namespace for one of its own. */
    private static final Pattern ENTITY = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");
    /** Containers besides chests and shulker boxes that Iris fills itself. */
    private static final Set<String> FILLED = Set.of("barrel", "dispenser", "dropper", "hopper");
    /** Blocks only the game fills, from its own tables. */
    private static final Set<String> GAME_FILLED = Set.of("crafter", "decorated_pot", "suspicious_sand", "suspicious_gravel");

    private final File pack;
    private final List<String> errors;
    /** The fields that hold decorations, which are vines until they name a block. */
    private static final Set<String> DECORATIONS = Set.of("decorations", "overgrowth");

    private String source = "";

    private ProceduralContentsCheck(File pack, List<String> errors) {
        this.pack = pack;
        this.errors = errors;
    }

    static void validate(File pack, List<String> errors) {
        ProceduralContentsCheck check = new ProceduralContentsCheck(pack, errors);
        check.folder(new File(pack, "procedural"));
        check.layouts(new File(pack, "structures"));
        File[] snippets = new File(pack, "snippet").listFiles((folder, name) -> name.startsWith("procedural-") || name.startsWith("dungeon-"));
        if (snippets != null) {
            for (File snippet : snippets) {
                check.folder(snippet);
            }
        }
    }

    private void folder(File folder) {
        for (File file : PackValidationIo.listJsonRecursive(folder)) {
            search(file, PackValidationIo.readValue(file));
        }
    }

    /** The parts of structures that are built instead of placed from objects. */
    private void layouts(File structures) {
        for (File file : PackValidationIo.listJsonRecursive(structures)) {
            JSONObject json = PackValidationIo.readJson(file);
            search(file, json == null ? null : json.optJSONObject("layout"));
        }
    }

    private void search(File file, Object json) {
        if (json != null) {
            source = pack.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
            search(json, "minecraft:chest");
        }
    }

    /** {@code unset} is the block an entry stands for when it names none. */
    private void search(Object value, String unset) {
        if (value instanceof JSONObject json) {
            check(json, unset);
            for (String field : json.keySet()) {
                search(json.opt(field), DECORATIONS.contains(field) ? "minecraft:vine" : "minecraft:chest");
            }
        } else if (value instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) {
                search(array.opt(i), unset);
            }
        }
    }

    private void check(JSONObject json, String unset) {
        // A palette can hold any block, so only its references are checked.
        String block = json.has("palette") ? null : blockName(json.optString("block", unset));
        if (json.opt("loot") instanceof JSONArray tables) {
            for (int i = 0; i < tables.length(); i++) {
                loot(tables.optString(i, ""), block);
            }
        }
        if (json.opt("spawner") instanceof String entity && !entity.isBlank()) {
            require(ENTITY.matcher(entity).matches(), "spawner entity " + entity + " is not a key such as minecraft:zombie");
            require(block == null || block.equals("spawner"), "spawner is set on " + block + ", which is no spawner");
        }
        if (json.opt("marker") instanceof String marker && !marker.isBlank()) {
            require(new File(pack, "markers/" + marker + ".json").isFile(), "unknown marker " + marker);
        }
        if (json.opt("sign") instanceof JSONArray lines && lines.length() > 0) {
            require(block == null || block.endsWith("_sign"), "sign is set on " + block + ", which is no sign");
            require(lines.length() <= PackLimits.SIGN_LINES, "a sign has " + PackLimits.SIGN_LINES + " lines, not " + lines.length());
        }
    }

    private void loot(String table, String block) {
        if (ObjectFixture.isGameTable(table)) {
            require(GAME_KEY.matcher(table).matches(), "loot table " + table + " is not a key such as minecraft:chests/simple_dungeon");
            require(block == null || filled(block) || GAME_FILLED.contains(block), "loot is set on " + block + ", which holds none");
        } else {
            require(!table.isBlank() && new File(pack, "loot/" + table + ".json").isFile(), "unknown loot table " + table);
            require(block == null || filled(block), "loot table " + table + " is this pack's, which " + block + " cannot hold");
        }
    }

    private static boolean filled(String block) {
        return FILLED.contains(block) || block.endsWith("shulker_box") || block.endsWith("chest") && !block.equals("ender_chest");
    }

    /** The name of a game block without its states; null for a block of another mod, whose contents are unknown. */
    private static String blockName(String block) {
        String name = block.split("\\[", 2)[0].trim();
        return name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name.contains(":") ? null : name;
    }

    private void require(boolean ok, String message) {
        if (!ok) {
            errors.add(source + " — " + message);
        }
    }
}
