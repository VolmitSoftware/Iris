package art.arcane.iris.world.history;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RegenerationSurroundingsTest {
    private static final int REACH = 3;

    private final Map<String, Integer> grounds = new HashMap<>();
    private final List<String> terrains = new ArrayList<>();
    private final RegenerationSurroundings.Maker<String, Supplier<String>> maker = new RegenerationSurroundings.Maker<>() {
        @Override
        public Supplier<String> ground(int x, int z, Supplier<String> terrain) {
            grounds.merge(x + "," + z, 1, Integer::sum);
            return terrain;
        }

        @Override
        public String terrain(int x, int z) {
            terrains.add(x + "," + z);
            return "made " + x + "," + z;
        }

        @Override
        public void within(int x, int z, Runnable work) {
            work.run();
        }
    };

    @Test
    public void eachGroundIsMadeOnceForAllTurnsOfAPass() {
        List<RegenerationPosition> area = square(2);
        RegenerationSurroundings<String, Supplier<String>> surroundings = new RegenerationSurroundings<>(area, maker);
        for (RegenerationPosition turn : area) {
            surroundings.replace(turn.x(), turn.z(), "own");
            lookAround(surroundings, turn);
            surroundings.leave(turn.x(), turn.z());
        }

        assertEquals(11 * 11, grounds.size());
        assertTrue(grounds.values().stream().allMatch(made -> made == 1));
        assertTrue(terrains.isEmpty());
    }

    @Test
    public void aGroundIsDroppedWithTheLastTurnThatCanLookAtIt() {
        RegenerationSurroundings<String, Supplier<String>> surroundings = new RegenerationSurroundings<>(
                List.of(new RegenerationPosition(0, 0), new RegenerationPosition(1, 0)), maker);
        Supplier<String> behind = surroundings.at(-3, 0);
        Supplier<String> shared = surroundings.at(3, 3);

        surroundings.leave(0, 0);

        assertNotSame(behind, surroundings.at(-3, 0));
        assertSame(shared, surroundings.at(3, 3));
        surroundings.leave(1, 0);
        assertNotSame(shared, surroundings.at(3, 3));
    }

    @Test
    public void terrainIsMadeOnlyOnRequestAndTheReplacedChunkLendsItsOwn() {
        RegenerationSurroundings<String, Supplier<String>> surroundings = new RegenerationSurroundings<>(square(1), maker);
        surroundings.replace(0, 0, "own");
        Supplier<String> replaced = surroundings.at(0, 0);
        Supplier<String> neighbour = surroundings.at(1, 0);
        assertTrue(terrains.isEmpty());

        assertEquals("own", replaced.get());
        assertEquals("made 1,0", neighbour.get());
        assertEquals(List.of("1,0"), terrains);
    }

    private static List<RegenerationPosition> square(int radius) {
        List<RegenerationPosition> area = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                area.add(new RegenerationPosition(x, z));
            }
        }
        return area;
    }

    private static void lookAround(RegenerationSurroundings<String, Supplier<String>> surroundings, RegenerationPosition turn) {
        for (int x = turn.x() - REACH; x <= turn.x() + REACH; x++) {
            for (int z = turn.z() - REACH; z <= turn.z() + REACH; z++) {
                surroundings.at(x, z);
            }
        }
    }
}
