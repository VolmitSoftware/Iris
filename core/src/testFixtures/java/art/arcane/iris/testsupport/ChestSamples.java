package art.arcane.iris.testsupport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * Tables and the content their chests had before {@code LootDraw} existed. The type of an entry is its place in the
 * table, so a chest reads as {@code place*amount/damage} in the order the items were drawn.
 *
 * <p>The tables are JSON because NeoForge refuses mod classes that a library creates.
 */
public final class ChestSamples {
    private static final long[] SEEDS = {0L, -1L, 417L, 90_071_992_547L, Long.MIN_VALUE + 11L};
    private static final int POSITIONS = 400;

    public interface Chest {
        String content(long seed, int x, int y, int z);
    }

    /** The uses each item has, so a draw for the wear stands between two draws for the table. */
    public static final int DURABILITY = 55;

    private ChestSamples() {
    }

    /** The short hash of 2,000 chests of each table. */
    public static Map<String, String> content() {
        return Map.of("plain", "7c15dbb176a9b9d49988acdd", "rare", "cff7839dd4e655d5963356f0",
                "mixed", "108a93bb6ebe440f28e83cee", "full", "fe10956725f77e933aa0f81c");
    }

    /** The JSON of each table. */
    public static Map<String, String> tables() {
        return Map.of("plain", table("plain", 1, 1, 5, 10, entry(0, 1, 1, 1), entry(1, 1, 2, 9), entry(2, 1, 64, 16)),
                "rare", table("rare", 2, 0, 8, 24, entry(0, 3, 1, 1), entry(1, 1, 1, 64), entry(2, 7, 4, 4), entry(3, 40, 1, 2),
                        entry(4, 1, 1, 3)),
                "mixed", table("mixed", 1, 9, 3, 12, "{\"slotTypes\": \"FUEL\", \"type\": \"chest:0\", \"minAmount\": 1, \"maxAmount\": 3}", "null",
                        entry(2, 1, 0, 0), "{\"type\": \"gone:item\", \"minAmount\": 3, \"maxAmount\": 5}", entry(4, 2, -3, 4)),
                "full", table("full", 1, 64, 64, 256, entry(0, 1, 1, 64), entry(1, 5, 2, 2)));
    }

    public static String digest(Chest chest) {
        StringBuilder all = new StringBuilder();
        for (long seed : SEEDS) {
            for (int index = 0; index < POSITIONS; index++) {
                all.append(chest.content(seed, index * 37 - 6_000, index % 384 - 64, 9_000 - index * index)).append('\n');
            }
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String table(String name, int rarity, int minPicked, int maxPicked, int maxTries, String... entries) {
        return "{\"name\": \"%s\", \"rarity\": %d, \"minPicked\": %d, \"maxPicked\": %d, \"maxTries\": %d, \"loot\": [%s]}"
                .formatted(name, rarity, minPicked, maxPicked, maxTries, String.join(", ", entries));
    }

    private static String entry(int place, int rarity, int minAmount, int maxAmount) {
        return "{\"type\": \"chest:%d\", \"rarity\": %d, \"minAmount\": %d, \"maxAmount\": %d}"
                .formatted(place, rarity, minAmount, maxAmount);
    }
}
