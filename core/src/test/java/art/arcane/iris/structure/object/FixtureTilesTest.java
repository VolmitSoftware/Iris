package art.arcane.iris.structure.object;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class FixtureTilesTest {
    private static final ObjectFixture BLAZES = ObjectFixture.of(List.of(), "minecraft:blaze", null, List.of());

    /** Minecraft 1.21.1 lights a world with the same number that tells monsters whether it is dark. */
    @Test
    public void aSpawnerInAFullyLitWorldBringsItsOwnLightRuleOn1_21_1() {
        Map<String, Object> range = Map.of("min_inclusive", 0, "max_inclusive", 11);

        assertEquals(Map.of("block_light_limit", range, "sky_light_limit", range),
                spawnData(DataVersion.V1_21_1, true).get("custom_spawn_rules"));
    }

    @Test
    public void everyOtherSpawnerFollowsTheRulesOfItsMob() {
        Map<String, Object> plain = Map.of("entity", Map.of("id", "minecraft:blaze"));

        assertEquals(plain, spawnData(DataVersion.V1_21_1, false));
        assertEquals(plain, spawnData(DataVersion.getLatest(), true));
    }

    private static Map<?, ?> spawnData(DataVersion version, boolean fullbright) {
        KMap<String, Object> properties = FixtureTiles.properties(BLAZES, null, 0, version, fullbright);
        return (Map<?, ?>) properties.get("SpawnData");
    }
}
