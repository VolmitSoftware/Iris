package art.arcane.iris.probe.browser;

import art.arcane.iris.world.loot.InventorySlotType;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.LootDraw;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The chests of all builds hold what {@link LootDraw} draws for Iris. */
public final class PreviewChestsTest {
    private static final int[] ANY = {};
    private static final int CHESTS = 40;

    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void everyBuildFillsTheChestsOfIris() throws IOException, InterruptedException {
        Random random = new Random(53L);
        JsonObject files = new JsonObject();
        JsonArray requests = new JsonArray();
        int[][] expected = new int[24][];
        for (int number = 0; number < expected.length; number++) {
            IrisLootTable table = table(random);
            table.setLoadKey("ruins/table-" + number);
            files.addProperty("loot/" + table.getLoadKey() + ".json", json(table));
            JsonObject chests = new JsonObject();
            chests.addProperty("table", table.getLoadKey());
            chests.addProperty("from", number * 5);
            chests.addProperty("to", number * 5 + CHESTS);
            chests.add("sizes", new Gson().toJsonTree(new int[]{16, 1}));
            JsonObject request = new JsonObject();
            request.add("chests", chests);
            requests.add(request);
            expected[number] = drawn(table, number * 5);
        }

        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers");
            for (int number = 0; number < expected.length; number++) {
                int[] filled = new Gson().fromJson(answers.get(number), int[].class);
                assertArrayEquals(build + " " + number, expected[number], summed(filled));
                slotsHoldWhatFits(filled, 16, 1);
            }
        }
    }

    @Test
    public void nothingComesFromAnEntryWithoutAnItem() {
        PreviewPack pack = new PreviewPack();
        pack.put("loot/empty.json", "{\"minPicked\": 5, \"loot\": [{}, {\"type\": \" \"}, {\"type\": \"AIR\"}, {\"type\": \"minecraft:air\"},"
                + " {\"type\": \"stick\", \"slotTypes\": \"FUEL\"}]}");
        pack.put("loot/nothing.json", "{}");

        int[] empty = pack.chests("empty", 0, CHESTS, ANY);

        assertEquals(PreviewChests.SLOTS * 2 + 5, empty.length);
        assertTrue(Arrays.stream(empty).allMatch(number -> number == -1 || number == 0));
        assertEquals(PreviewChests.SLOTS * 2, pack.chests("nothing", 0, 1, ANY).length);
    }

    @Test
    public void aFullChestLosesTheRest() {
        PreviewPack pack = new PreviewPack();
        pack.put("loot/swords.json", "{\"minPicked\": 40, \"maxPicked\": 40, \"maxTries\": 40, \"loot\": [{\"type\": \"stone_sword\"}]}");

        assertEquals(PreviewChests.SLOTS, summed(pack.chests("swords", 3, 4, new int[]{1}))[0]);
        assertEquals(40, summed(pack.chests("swords", 3, 4, ANY))[0]);
    }

    @Test
    public void anEditAndASharedListOfDropsShowInTheNextChest() {
        PreviewPack pack = new PreviewPack();
        pack.put("loot/shared.json", "{\"minPicked\": 5, \"maxTries\": 99, \"loot\": [\"snippet/loot/food\", {\"type\": \"stick\"}]}");
        pack.put("snippet/loot/food.json", "[{\"type\": \"bread\", \"minAmount\": 3, \"maxAmount\": 3}, {\"type\": \"apple\"}]");
        assertEquals(3, summed(pack.chests("shared", 0, 1, ANY)).length / 2);

        pack.put("snippet/loot/food.json", "[{\"type\": \"bread\", \"minAmount\": 2, \"maxAmount\": 2}]");
        int[] changed = summed(pack.chests("shared", 0, 1, ANY));

        assertEquals(2, changed.length / 2);
        assertEquals(5, changed[0] / 2 + changed[1]);
    }

    /** The items of each entry in the first chest and the chests that hold it, while no chest is full. */
    private static int[] drawn(IrisLootTable table, int from) {
        int entries = table.getLoot().size();
        int[] expected = new int[entries * 2];
        for (int chest = from; chest < from + CHESTS; chest++) {
            int[] amounts = new int[entries];
            LootDraw.draw(table, 0L, InventorySlotType.STORAGE, chest, 0, 0, (entry, index, rng) -> amounts[index] += LootDraw.amount(entry, rng));
            for (int entry = 0; entry < entries; entry++) {
                expected[entry] += chest == from ? amounts[entry] : 0;
                expected[entries + entry] += amounts[entry] > 0 ? 1 : 0;
            }
        }
        return expected;
    }

    private static int[] summed(int[] filled) {
        int entries = filled.length - PreviewChests.SLOTS * 2;
        int[] summed = new int[entries * 2];
        System.arraycopy(filled, PreviewChests.SLOTS * 2, summed, entries, entries);
        for (int slot = 0; slot < PreviewChests.SLOTS; slot++) {
            if (filled[slot * 2] >= 0) {
                summed[filled[slot * 2]] += filled[slot * 2 + 1];
            }
        }
        return summed;
    }

    private static void slotsHoldWhatFits(int[] filled, int... sizes) {
        for (int slot = 0; slot < PreviewChests.SLOTS; slot++) {
            int entry = filled[slot * 2];
            int amount = filled[slot * 2 + 1];
            assertTrue(entry < 0 ? amount == 0 : amount > 0 && amount <= (entry < sizes.length ? sizes[entry] : 64));
        }
    }

    private static IrisLootTable table(Random random) {
        KList<IrisLoot> loot = new KList<>();
        for (int entry = random.nextInt(1, 7); entry > 0; entry--) {
            int least = random.nextInt(1, 4);
            loot.add(new IrisLoot().setType("minecraft:item_" + entry).setRarity(random.nextInt(1, 6)).setMinAmount(least)
                    .setMaxAmount(random.nextInt(least, 5)).setSlotTypes(random.nextInt(5) == 0 ? InventorySlotType.FUEL : InventorySlotType.STORAGE));
        }
        return new IrisLootTable().setName("Table").setRarity(random.nextInt(1, 3)).setMinPicked(random.nextInt(0, 4))
                .setMaxPicked(random.nextInt(1, 7)).setMaxTries(random.nextInt(1, 30)).setLoot(loot);
    }

    private static String json(IrisLootTable table) {
        JsonArray loot = new JsonArray();
        for (IrisLoot entry : table.getLoot()) {
            JsonObject written = new JsonObject();
            written.addProperty("type", entry.getTypeKey());
            written.addProperty("rarity", entry.getRarity());
            written.addProperty("minAmount", entry.getMinAmount());
            written.addProperty("maxAmount", entry.getMaxAmount());
            written.addProperty("slotTypes", entry.getSlotTypes().name());
            loot.add(written);
        }
        JsonObject written = new JsonObject();
        written.addProperty("name", table.getName());
        written.addProperty("rarity", table.getRarity());
        written.addProperty("minPicked", table.getMinPicked());
        written.addProperty("maxPicked", table.getMaxPicked());
        written.addProperty("maxTries", table.getMaxTries());
        written.add("loot", loot);
        return written.toString();
    }
}
