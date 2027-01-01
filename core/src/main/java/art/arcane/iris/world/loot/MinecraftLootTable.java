/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris.world.loot;

import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.volmlib.util.format.Form;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** A loot table of a pack as Minecraft reads one, in the form of 26.3. */
public final class MinecraftLootTable {
    private static final long WEIGHT_CEILING = 1_000_000L;
    /** A total this large leaves the share of empty rolls exact to a tenth of a percent. */
    private static final long FINE_WEIGHT = 1_000L;
    private static final double SMALLEST_BLANK_SHARE = 0.01D;
    private static final String NAMESPACE = "iris:";
    private static final String GAME = "minecraft:";
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final Pattern NOT_IN_PATHS = Pattern.compile("[^a-z0-9/._-]");
    private static final String COLOR_CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";
    private static final int LORE_WIDTH = 24;
    private static final Set<String> DAMAGEABLE_SUFFIXES = Set.of("_sword", "_pickaxe", "_axe", "_shovel", "_hoe", "_helmet",
            "_chestplate", "_leggings", "_boots", "_spear", "bow", "trident", "shield", "fishing_rod", "shears",
            "flint_and_steel", "elytra", "mace", "_on_a_stick", "brush");

    private MinecraftLootTable() {
    }

    /** The key a container names the table by. */
    public static String id(String dimension, String table) {
        return NAMESPACE + path(dimension) + "/" + path(table);
    }

    /**
     * What keeps the game from rolling the table itself, or null for nothing.
     *
     * @param items whether the game has an item
     */
    public static String obstacle(IrisLootTable table, Predicate<String> items) {
        for (IrisLoot loot : table.getLoot()) {
            if (loot == null) {
                continue;
            }
            Optional<String> item = identifier(loot.getTypeKey());
            if (item.isPresent() && !item.get().startsWith(GAME) && !items.test(item.get())) {
                return "the item " + item.get() + " belongs to a plugin";
            }
            String field = loot.getItemFlags().isNotEmpty() ? "itemFlags"
                    : loot.getAttributes().isNotEmpty() ? "attributes"
                    : loot.getDyeColorKey() != null ? "dyeColor"
                    : loot.getLeatherColor() != null ? "leatherColor"
                    : loot.getCustomNbt() != null && !loot.getCustomNbt().isEmpty() ? "customNbt" : null;
            if (field != null) {
                return loot.getTypeKey() + " uses " + field;
            }
        }
        return null;
    }

    /** The table without the items the game lacks. */
    public static JsonObject write(IrisLootTable table, Predicate<String> items) {
        return write(table, items, key -> true);
    }

    public static JsonObject write(IrisLootTable table, Predicate<String> items, Predicate<String> enchantments) {
        List<IrisLoot> drawn = new ArrayList<>();
        List<String> names = new ArrayList<>();
        BigInteger common = BigInteger.ONE;
        for (IrisLoot loot : table.getLoot()) {
            Optional<String> item = loot == null ? Optional.empty() : identifier(loot.getTypeKey()).filter(items);
            if (item.isEmpty()) {
                continue;
            }
            drawn.add(loot);
            names.add(item.get());
            BigInteger rarity = BigInteger.valueOf(rarity(loot));
            common = common.multiply(rarity).divide(common.gcd(rarity));
        }
        boolean exact = common.compareTo(BigInteger.valueOf(WEIGHT_CEILING)) <= 0;
        long[] weights = new long[drawn.size() + 1];
        long total = 0;
        for (int index = 0; index < drawn.size(); index++) {
            int rarity = rarity(drawn.get(index));
            weights[index] = exact ? common.longValue() / rarity : Math.max(1, Math.round(WEIGHT_CEILING / (double) rarity));
            total += weights[index];
        }
        addBlanks(table, drawn, weights, total);
        JsonArray entries = new JsonArray();
        for (int index = 0; index < drawn.size(); index++) {
            JsonObject entry = typed("minecraft:item");
            entry.addProperty("name", names.get(index));
            entry.addProperty("weight", weights[index]);
            List<JsonObject> functions = functions(drawn.get(index), names.get(index), enchantments);
            if (!functions.isEmpty()) {
                entry.add("modifier", array(functions));
            }
            entries.add(entry);
        }
        if (weights[drawn.size()] > 0) {
            JsonObject nothing = typed("minecraft:empty");
            nothing.addProperty("weight", weights[drawn.size()]);
            entries.add(nothing);
        }
        JsonObject pool = new JsonObject();
        pool.add("entries", entries);
        pool.add("rolls", range(table.getMinPicked(), table.getMaxPicked()));
        return chest(List.of(pool));
    }

    public static JsonObject chest(List<JsonObject> pools) {
        JsonObject table = typed("minecraft:chest");
        table.add("pools", array(pools));
        return table;
    }

    public static Optional<String> identifier(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String lowered = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        String id = lowered.indexOf(':') < 0 ? GAME + lowered : lowered;
        return IDENTIFIER.matcher(id).matches() ? Optional.of(id) : Optional.empty();
    }

    /** With the color codes of a pack as the game writes them. */
    public static String colored(String text) {
        char[] characters = text.toCharArray();
        for (int index = 0; index < characters.length - 1; index++) {
            if (characters[index] == '&' && COLOR_CODES.indexOf(characters[index + 1]) >= 0) {
                characters[index] = '\u00a7';
                characters[index + 1] = Character.toLowerCase(characters[index + 1]);
            }
        }
        return new String(characters);
    }

    /** Colored lines, long ones broken up. */
    public static List<String> lore(List<String> authored) {
        List<String> lines = new ArrayList<>();
        for (String line : authored) {
            String colored = colored(line);
            if (colored.length() <= LORE_WIDTH) {
                lines.add(colored);
                continue;
            }
            for (String wrapped : Form.wrapWords(colored, LORE_WIDTH).split("\n")) {
                lines.add(wrapped.trim());
            }
        }
        return lines;
    }

    /** Iris gives up after some tries, so rare entries leave a container emptier. The game fills every roll without these. */
    private static void addBlanks(IrisLootTable table, List<IrisLoot> drawn, long[] weights, long total) {
        double rolls = (table.getMinPicked() + table.getMaxPicked()) / 2D;
        double expected = expectedItems(table, drawn);
        if (expected <= 0 || 1 - expected / rolls < SMALLEST_BLANK_SHARE) {
            return;
        }
        long scale = Math.ceilDiv(FINE_WEIGHT, total);
        long divisor = 0;
        weights[drawn.size()] = Math.round(total * scale * (rolls / expected - 1));
        for (int index = 0; index < weights.length; index++) {
            weights[index] *= index < drawn.size() ? scale : 1;
            divisor = BigInteger.valueOf(divisor).gcd(BigInteger.valueOf(weights[index])).longValue();
        }
        for (int index = 0; index < weights.length; index++) {
            weights[index] /= divisor;
        }
    }

    /** How many items {@link LootDraw#draw} gives a container on average. */
    static double expectedItems(IrisLootTable table, List<IrisLoot> drawn) {
        // An entry is in or out for the whole container, however often it is tried.
        double[] entriesIn = new double[drawn.size() + 1];
        entriesIn[0] = 1;
        for (int index = 0; index < drawn.size(); index++) {
            double chance = 1D / ((double) rarity(drawn.get(index)) * Math.max(1, table.getRarity()));
            for (int in = index + 1; in > 0; in--) {
                entriesIn[in] = entriesIn[in] * (1 - chance) + entriesIn[in - 1] * chance;
            }
            entriesIn[0] *= 1 - chance;
        }
        int least = Math.min(table.getMinPicked(), table.getMaxPicked());
        int most = Math.max(table.getMinPicked(), table.getMaxPicked());
        double expected = 0;
        for (int in = 1; in <= drawn.size(); in++) {
            double hit = in / (double) drawn.size();
            // Chances of 0, 1, 2 ... items so far, the last one standing for that many or more.
            double[] found = new double[most + 1];
            found[0] = 1;
            for (int tries = 0; tries < table.getMaxTries(); tries++) {
                for (int items = most; items > 0; items--) {
                    found[items] = found[items] * (items == most ? 1 : 1 - hit) + found[items - 1] * hit;
                }
                found[0] *= most == 0 ? 1 : 1 - hit;
            }
            double items = 0;
            for (int picks = least; picks <= most; picks++) {
                for (int count = 1; count <= most; count++) {
                    items += Math.min(picks, count) * found[count];
                }
            }
            expected += entriesIn[in] * items / (most - least + 1);
        }
        return expected;
    }

    private static List<JsonObject> functions(IrisLoot loot, String item, Predicate<String> enchantments) {
        List<JsonObject> functions = new ArrayList<>();
        if (loot.getMinAmount() != 1 || loot.getMaxAmount() != 1) {
            JsonObject count = typed("minecraft:set_count");
            count.add("count", range(loot.getMinAmount(), loot.getMaxAmount()));
            functions.add(count);
        }
        if (damageable(item) && (loot.getMinDurability() != 1 || loot.getMaxDurability() != 1)) {
            JsonObject damage = typed("minecraft:set_damage");
            JsonObject left = typed("minecraft:uniform");
            left.addProperty("max", (float) clampUnit(Math.max(loot.getMinDurability(), loot.getMaxDurability())));
            left.addProperty("min", (float) clampUnit(Math.min(loot.getMinDurability(), loot.getMaxDurability())));
            damage.add("damage", left);
            functions.add(damage);
        }
        if (loot.getDisplayName() != null && !loot.getDisplayName().isBlank()) {
            JsonObject name = typed("minecraft:set_name");
            name.addProperty("name", colored(loot.getDisplayName()));
            name.addProperty("target", "custom_name");
            functions.add(name);
        }
        if (!loot.getLore().isEmpty()) {
            JsonObject lore = typed("minecraft:set_lore");
            JsonArray lines = new JsonArray();
            lore(loot.getLore()).forEach(lines::add);
            lore.add("lore", lines);
            lore.addProperty("mode", "replace_all");
            functions.add(lore);
        }
        if (loot.isUnbreakable() || loot.getCustomModel() != null) {
            functions.add(components(loot));
        }
        loot.getEnchantments().stream().filter(Objects::nonNull).map(entry -> enchantment(entry, enchantments))
                .flatMap(Optional::stream).forEach(functions::add);
        return functions;
    }

    private static JsonObject components(IrisLoot loot) {
        JsonObject components = new JsonObject();
        if (loot.isUnbreakable()) {
            components.add("minecraft:unbreakable", new JsonObject());
        }
        if (loot.getCustomModel() != null) {
            JsonArray numbers = new JsonArray();
            numbers.add(loot.getCustomModel());
            JsonObject model = new JsonObject();
            model.add("floats", numbers);
            components.add("minecraft:custom_model_data", model);
        }
        JsonObject set = typed("minecraft:set_components");
        set.add("components", components);
        return set;
    }

    private static Optional<JsonObject> enchantment(IrisEnchantment enchantment, Predicate<String> available) {
        return identifier(enchantment.getEnchantment()).filter(available).map(id -> {
            JsonObject enchant = typed("minecraft:set_enchantments");
            JsonObject levels = new JsonObject();
            levels.add(id, range(enchantment.getMinLevel(), enchantment.getMaxLevel()));
            enchant.add("enchantments", levels);
            enchant.addProperty("add", true);
            if (enchantment.getChance() < 1) {
                JsonObject chance = typed("minecraft:random_chance");
                chance.addProperty("chance", (float) Math.max(0, enchantment.getChance()));
                enchant.add("condition", chance);
            }
            return enchant;
        });
    }

    private static JsonObject typed(String type) {
        JsonObject object = new JsonObject();
        object.addProperty("type", type);
        return object;
    }

    private static JsonElement range(int first, int second) {
        if (first == second) {
            return new JsonPrimitive(first);
        }
        JsonObject range = typed("minecraft:uniform");
        range.addProperty("max", Math.max(first, second));
        range.addProperty("min", Math.min(first, second));
        return range;
    }

    private static JsonArray array(List<JsonObject> values) {
        JsonArray array = new JsonArray(values.size());
        values.forEach(array::add);
        return array;
    }

    private static int rarity(IrisLoot loot) {
        return Math.max(1, loot.getRarity());
    }

    private static boolean damageable(String item) {
        return DAMAGEABLE_SUFFIXES.stream().anyMatch(item::endsWith);
    }

    private static double clampUnit(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private static String path(String key) {
        return NOT_IN_PATHS.matcher(key.toLowerCase(Locale.ROOT)).replaceAll("_");
    }
}
