package art.arcane.iris.world.loot;

import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class KeptLootTest {
    @Test
    public void theTableOfTheObjectComesBeforeThoseOfTheLand() {
        for (int seed = 0; seed < 20; seed++) {
            assertEquals("object", KeptLoot.only(List.of("object", "region", "biome"), "object", new RNG(seed)));
        }
    }

    @Test
    public void everyTableOfTheLandGetsItsTurnOnceTheObjectHasNone() {
        Set<String> drawn = new HashSet<>();
        for (int seed = 0; seed < 60; seed++) {
            drawn.add(KeptLoot.only(List.of("region", "biome"), seed % 2 == 0 ? null : "cleared",
                    LootDraw.containerRng(seed, 1, 2, 3)));
        }

        assertEquals(Set.of("region", "biome"), drawn);
    }

    @Test
    public void containersHaveSeedsOfTheirOwn() {
        assertEquals(KeptLoot.seed(5L, 1, 2, 3), KeptLoot.seed(5L, 1, 2, 3));
        assertNotEquals(KeptLoot.seed(5L, 1, 2, 3), KeptLoot.seed(5L, 2, 2, 3));
    }
}
