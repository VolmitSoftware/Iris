package art.arcane.iris.world.loot;

import art.arcane.iris.pack.datapack.OlderLootTables;
import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MinecraftLootTableTest {
    private static final int CONTAINERS = 40_000;

    @Test
    public void containersNameATableByItsDimensionAndPath() {
        assertEquals("iris:overworld/buildings/home", MinecraftLootTable.id("overworld", "buildings/home"));
        assertEquals("iris:my_world/old_chest", MinecraftLootTable.id("My World", "Old Chest"));
    }

    @Test
    public void rarityBecomesWeight() {
        JsonArray entries = entries(MinecraftLootTable.write(table(1, 5, 256, entry("DIAMOND", 1), entry("gold_ingot", 2),
                entry("minecraft:emerald", 4)), item -> true));

        assertEquals(3, entries.size());
        assertEquals("minecraft:diamond", entries.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(List.of(4, 2, 1), entries.asList().stream().map(entry -> entry.getAsJsonObject().get("weight").getAsInt()).toList());
    }

    @Test
    public void theGameGivesAsManyItemsAsIrisDoes() {
        for (IrisLootTable table : List.of(
                table(1, 5, 10, entry("stone", 1), entry("diamond", 8)),
                table(2, 4, 3, entry("stone", 3), entry("diamond", 3), entry("apple", 2)),
                table(0, 6, 40, entry("stone", 20), entry("diamond", 5)).setRarity(2),
                table(3, 3, 256, entry("stone", 1), entry("apple", 1)))) {
            double drawn = 0;
            for (int container = 0; container < CONTAINERS; container++) {
                drawn += LootDraw.draw(table, 71L, container * 7, 40, container * -3, (entry, index, rng) -> entry).size();
            }

            JsonArray entries = entries(MinecraftLootTable.write(table, item -> true));
            double items = 0;
            double all = 0;
            for (int index = 0; index < entries.size(); index++) {
                JsonObject entry = entries.get(index).getAsJsonObject();
                double weight = entry.get("weight").getAsDouble();
                all += weight;
                items += entry.get("type").getAsString().equals("minecraft:item") ? weight : 0;
            }
            double given = items / all * (table.getMinPicked() + table.getMaxPicked()) / 2D;

            assertEquals(drawn / CONTAINERS, given, 0.03 * Math.max(1, given));
        }
    }

    @Test
    public void itemsTheGameLacksAreLeftOut() {
        IrisLootTable table = table(1, 2, 256, entry("stone", 1), entry("copper_spear", 1));

        assertNull(MinecraftLootTable.obstacle(table, item -> !item.endsWith("spear")));
        assertEquals(1, entries(MinecraftLootTable.write(table, item -> !item.endsWith("spear"))).size());
    }

    @Test
    public void theGameCannotRollItemsOfPluginsNorEverySettingOfIris() {
        assertEquals("the item nexo:ruby belongs to a plugin",
                MinecraftLootTable.obstacle(table(1, 1, 10, entry("nexo:ruby", 1)), item -> item.startsWith("minecraft:")));
        assertNull(MinecraftLootTable.obstacle(table(1, 1, 10, entry("create:cogwheel", 1)), item -> true));
        IrisLoot hidden = entry("bow", 1);
        hidden.setItemFlags(new KList<>("HIDE_ENCHANTS"));
        assertEquals("bow uses itemFlags", MinecraftLootTable.obstacle(table(1, 1, 10, hidden), item -> true));
    }

    @Test
    public void namesAndLoreKeepTheirColors() {
        IrisLoot loot = entry("bow", 1);
        loot.setDisplayName("&6Old Bow");
        loot.setLore(new KList<>("&7Strung with hair from a horse nobody remembers"));

        JsonArray functions = entries(MinecraftLootTable.write(table(1, 1, 10, loot), item -> true)).get(0).getAsJsonObject()
                .getAsJsonArray("modifier");

        assertEquals("\u00a76Old Bow", functions.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("custom_name", functions.get(0).getAsJsonObject().get("target").getAsString());
        assertTrue(functions.get(1).getAsJsonObject().getAsJsonArray("lore").size() > 1);
    }

    @Test
    public void olderVersionsNameThePartsDifferently() {
        IrisLoot loot = entry("bow", 1);
        loot.setMaxAmount(3);
        loot.setCustomModel(7);
        loot.setEnchantments(new KList<>(new IrisEnchantment().setEnchantment("minecraft:power").setMinLevel(1).setMaxLevel(2).setChance(0.5)));

        JsonObject renamed = OlderLootTables.renamed(MinecraftLootTable.write(table(1, 1, 10, loot), item -> true));
        JsonObject entry = entries(renamed).get(0).getAsJsonObject();
        JsonArray functions = entry.getAsJsonArray("functions");

        assertEquals("minecraft:item", entry.get("type").getAsString());
        assertFalse(entry.has("modifier"));
        assertEquals("minecraft:set_count", functions.get(0).getAsJsonObject().get("function").getAsString());
        assertEquals("minecraft:uniform", functions.get(0).getAsJsonObject().getAsJsonObject("count").get("type").getAsString());
        assertEquals(JsonParser.parseString("[{\"condition\":\"minecraft:random_chance\",\"chance\":0.5}]"),
                functions.get(2).getAsJsonObject().get("conditions"));
        assertEquals(7, OlderLootTables.withModelNumbers(renamed).getAsJsonArray("pools").get(0).getAsJsonObject()
                .getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonArray("functions").get(1).getAsJsonObject()
                .getAsJsonObject("components").get("minecraft:custom_model_data").getAsInt());
    }

    private static JsonArray entries(JsonObject table) {
        return table.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries");
    }

    private static IrisLoot entry(String type, int rarity) {
        IrisLoot loot = new IrisLoot();
        loot.setType(type);
        loot.setRarity(rarity);
        loot.setMinDurability(1);
        return loot;
    }

    private static IrisLootTable table(int least, int most, int tries, IrisLoot... entries) {
        IrisLootTable table = new IrisLootTable();
        table.setLoadKey("chest");
        table.setName("Chest");
        table.setMinPicked(least);
        table.setMaxPicked(most);
        table.setMaxTries(tries);
        table.setLoot(new KList<>(entries));
        return table;
    }
}
