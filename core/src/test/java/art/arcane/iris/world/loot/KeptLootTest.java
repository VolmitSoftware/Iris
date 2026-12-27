package art.arcane.iris.world.loot;

import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class KeptLootTest {
    @Test
    public void theTableOfTheObjectComesBeforeThoseOfTheLand() {
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(List.of("object"), KeptLoot.of(List.of("object", "region", "biome"), "object", table -> true, new RNG(seed)));
        }
    }

    @Test
    public void everyTableOfTheLandGetsItsTurnOnceTheObjectHasNone() {
        Set<List<String>> drawn = new HashSet<>();
        for (int seed = 0; seed < 60; seed++) {
            drawn.add(KeptLoot.of(List.of("region", "biome"), seed % 2 == 0 ? null : "cleared", table -> true,
                    LootDraw.containerRng(seed, 1, 2, 3)));
        }

        assertEquals(Set.of(List.of("region"), List.of("biome")), drawn);
    }

    @Test
    public void tablesForOneTimeAreAllRolledUnlessOneCanBeRerolled() {
        List<String> tables = List.of("object", "region", "biome");

        assertEquals(tables, KeptLoot.of(tables, "object", table -> false, new RNG(1)));
        assertEquals(List.of("object"), KeptLoot.of(tables, "object", "biome"::equals, new RNG(1)));
    }

    @Test
    public void tablesCanBeRerolledUnlessTheySayOtherwise() {
        assertTrue(new IrisLootTable().isRerollable());
        assertTrue(new IrisVanillaLootTable("minecraft:chests/simple_dungeon").isRerollable());
    }

    @Test
    public void containersHaveSeedsOfTheirOwn() {
        assertEquals(KeptLoot.seed(5L, 1, 2, 3), KeptLoot.seed(5L, 1, 2, 3));
        assertNotEquals(KeptLoot.seed(5L, 1, 2, 3), KeptLoot.seed(5L, 2, 2, 3));
    }
}
