package art.arcane.iris.generation.locator;

import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CaveLandingTest {
    private static final Predicate<Position2> PATCH = chunk -> chunk.getX() >= 0 && chunk.getX() <= 8 && chunk.getZ() >= 0 && chunk.getZ() <= 8;

    @Test
    public void aSearchThatEndsOnTheEdgeMovesIntoThePatch() {
        List<Position2> deeper = CaveLanding.around(new Position2(0, 4), PATCH).deeper();
        assertEquals(new Position2(2, 4), deeper.getFirst());
        assertEquals(8, deeper.size());
        assertTrue(deeper.toString(), deeper.stream().allMatch(PATCH));
    }

    @Test
    public void aSearchThatEndsInTheMiddleStaysThere() {
        assertEquals(List.of(), CaveLanding.around(new Position2(4, 4), PATCH).deeper());
    }

    @Test
    public void aThinStripStillOffersItsWidestPart() {
        Predicate<Position2> strip = chunk -> chunk.getZ() == 0 && chunk.getX() >= 0 && chunk.getX() <= 6;
        assertEquals(new Position2(2, 0), CaveLanding.around(new Position2(0, 0), strip).deeper().getFirst());
    }

    @Test
    public void onlyAPatchWithRoomOnEverySideIsWide() {
        assertFalse(CaveLanding.around(new Position2(0, 4), PATCH).strip());
        assertFalse(CaveLanding.around(new Position2(0, 0), chunk -> Math.abs(chunk.getX()) + Math.abs(chunk.getZ()) <= 2).strip());
        assertTrue(CaveLanding.around(new Position2(0, 0), chunk -> chunk.getX() == chunk.getZ()).strip());
        assertTrue(CaveLanding.around(new Position2(0, 0), chunk -> false).strip());
    }

    @Test
    public void theTallestGapComesFirst() {
        CaveLanding landing = new CaveLanding();
        for (int y = 10; y < 13; y++) {
            landing.open(0, y, 0);
        }
        for (int y = 40; y < 65; y++) {
            landing.open(5, y, 9);
        }
        landing.open(5, 20, 9);
        assertEquals(List.of(new CaveLanding.Gap(5, 40, 9, 25), new CaveLanding.Gap(0, 10, 0, 3), new CaveLanding.Gap(5, 20, 9, 1)),
                landing.tallestFirst(8, 0, 8));
    }
}
