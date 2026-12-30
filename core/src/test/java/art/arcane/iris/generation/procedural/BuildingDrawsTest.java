package art.arcane.iris.generation.procedural;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class BuildingDrawsTest {
    private ProceduralFixture fixture;

    @Before public void bind() throws Exception { fixture = ProceduralFixture.bind(); }
    @After public void unbind() { ProceduralFixture.unbind(); }

    private Map<String, String> house(int seed, int roof, int decor, int bend) {
        String recipe = """
                {"seed":%d,"materials":[{"role":"wall","block":"minecraft:stone"},
                   {"role":"floor","block":"minecraft:oak_planks"},{"role":"roof","block":"minecraft:bricks"}],
                 "parts":[{"building":{"width":19,"depth":17,"storeys":[2,5],"storeyHeight":5,
                     "roofSalt":%d,"furnitureSalt":%d,"roofs":[{"shape":"GABLE","bend":%d,"tilt":%d}],
                     "rooms":[{"name":"study","furniture":[{"at":"WALL","count":4,
                               "blocks":[{"fixture":{"block":"minecraft:bookshelf"}}]}]}]}}]}
                """.formatted(seed, roof, decor, bend, bend / 2);
        return BakedBlocks.of(fixture.written(recipe).previewVariant(0).orElseThrow());
    }

    @Test public void changingRoofDrawsCannotRerollFloorsAndFurnishings() {
        for (int i = 0; i < 8; i++) {
            var level = house(i, 1, 1, 0);
            var bent = house(i, 2, 1, 4);
            assertNotEquals(level, bent);
            level.keySet().removeIf(k -> BakedBlocks.position(k)[1] >= 9);
            bent.keySet().removeIf(k -> BakedBlocks.position(k)[1] >= 9);
            assertEquals(level, bent);
        }
    }

    @Test public void refurnishingLeavesTheRestOfTheBuildingAlone() {
        var a = house(79, 2, 1, 3);
        var b = house(79, 2, 2, 3);
        assertNotEquals(a, b);
        a.values().removeIf(block -> block.contains("bookshelf"));
        b.values().removeIf(block -> block.contains("bookshelf"));
        assertEquals(a, b);
    }
}
