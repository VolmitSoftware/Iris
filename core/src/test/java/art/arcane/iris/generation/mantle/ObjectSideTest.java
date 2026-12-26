package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.SampleLand;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ObjectSideTest {
    private final SampleLand land = new SampleLand();

    @Test
    public void aChunkOfOneOwnerIsOneSideWithItsMiddleColumn() {
        for (List<ObjectSide> sides : List.of(ObjectSide.of(null, 3, -2), ObjectSide.of(land, -1, 3), ObjectSide.of(land, 3, 3))) {
            assertEquals(1, sides.size());
            assertEquals(8, sides.getFirst().x() & 15);
            assertEquals(8, sides.getFirst().z() & 15);
            assertEquals(0, sides.getFirst().turn());
        }
        assertFalse(ObjectSide.of(land, -1, 3).getFirst().isLand());
        assertTrue(ObjectSide.of(land, 3, 3).getFirst().isLand());
    }

    @Test
    public void whereLandBeginsEachColumnBelongsToExactlyOneSide() {
        List<ObjectSide> sides = ObjectSide.of(land, 0, 3);
        assertEquals(2, sides.size());
        assertEquals(1, sides.stream().filter(ObjectSide::isLand).count());
        for (ObjectSide side : sides) {
            assertTrue("a side holds the column it takes its region from", side.holds(side.x(), side.z()));
        }
        for (int x = 0; x < 16; x++) {
            int column = x;
            assertEquals(1, sides.stream().filter(side -> side.holds(column, 50)).count());
            assertEquals(x >= SampleLand.FIRST, sides.stream().filter(side -> side.holds(column, 50)).findFirst().orElseThrow().owner() != LandPlan.IRIS);
        }
    }
}
