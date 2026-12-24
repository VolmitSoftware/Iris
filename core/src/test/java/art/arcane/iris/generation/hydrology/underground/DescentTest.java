package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DescentTest {
    private static final int TOP = 340;
    private static final float RIVER = 15f;

    private static HydrologySettings.SinkingRivers config() {
        return HydrologySettings.compile(new IrisHydrology(), 1337L, 319, 0, 768).underground().sinkingRivers();
    }

    @Test
    public void dropStaysInRangeForEveryRiver() {
        HydrologySettings.SinkingRivers config = config();
        for (long id = 0L; id < 500L; id++) {
            Descent descent = Descent.of(id, config, TOP, 100, RIVER);
            assertNotNull(descent);
            assertTrue("drop " + descent.drop(), descent.drop() >= config.drop().min() && descent.drop() <= config.drop().max());
            assertTrue("length " + descent.length(), descent.length() <= config.length().max());
            assertEquals(TOP, descent.levelAt(0f));
            assertEquals(TOP, descent.levelAt(RIVER - 0.1f));
            assertEquals(descent.bottom(), descent.levelAt(descent.hall() + 0.5f));
        }
    }

    @Test
    public void fallsKeepARunBetweenThem() {
        HydrologySettings.SinkingRivers config = config();
        for (long id = 0L; id < 500L; id++) {
            Descent descent = Descent.of(id, config, TOP, 100, RIVER);
            float before = Descent.COVERED;
            for (Descent.Step step : descent.steps()) {
                if (step.at() < Descent.COVERED) {
                    continue;
                }
                assertTrue("fall of " + step.height(), step.height() <= config.fallHeight().max());
                assertTrue("falls " + (step.at() - before) + " apart", step.at() - before >= 12.9f);
                before = step.at();
            }
        }
    }

    @Test
    public void riversMixCascadesTallFallsAndLongRuns() {
        HydrologySettings.SinkingRivers config = config();
        int mixed = 0;
        for (long id = 0L; id < 200L; id++) {
            List<Descent.Step> falls = Descent.of(id, config, TOP, 100, RIVER).steps().stream().filter(step -> step.at() >= Descent.COVERED).toList();
            int low = falls.stream().mapToInt(Descent.Step::height).min().orElseThrow();
            int high = falls.stream().mapToInt(Descent.Step::height).max().orElseThrow();
            float shortest = Float.MAX_VALUE;
            float longest = 0f;
            for (int fall = 1; fall < falls.size(); fall++) {
                shortest = Math.min(shortest, falls.get(fall).at() - falls.get(fall - 1).at());
                longest = Math.max(longest, falls.get(fall).at() - falls.get(fall - 1).at());
            }
            mixed += high >= 2.5F * low && longest >= 1.6F * shortest ? 1 : 0;
        }
        assertTrue("mixed " + mixed, mixed > 130);
    }

    @Test
    public void everyStepDropsAtLeastTwoBlocks() {
        for (int least = HydrologySettings.MIN_SINK_DROP; least < 40; least++) {
            IrisHydrology hydrology = new IrisHydrology();
            hydrology.getUnderground().getSinkingRivers().setDrop(new KList<>(least, least + 1)).setFallHeight(new KList<>(2, 2 + least % 9));
            HydrologySettings.SinkingRivers config = HydrologySettings.compile(hydrology, 1337L, 319, 0, 768).underground().sinkingRivers();
            for (long id = 0L; id < 60L; id++) {
                Descent descent = Descent.of(id, config, TOP, 100, RIVER);
                assertTrue("drop " + descent.drop(), descent.drop() >= least);
                for (Descent.Step step : descent.steps()) {
                    assertTrue("step of " + step.height(), step.height() >= 2 && step.height() <= Math.max(3, config.fallHeight().max()));
                }
            }
        }
    }

    @Test
    public void shortWayWithoutRoomForItsFallsIsRefused() {
        IrisHydrology hydrology = new IrisHydrology();
        hydrology.getUnderground().getSinkingRivers().setLength(new KList<>(64, 64)).setDrop(new KList<>(28, 28))
                .setFallHeight(new KList<>(2, 32)).setHallRadius(new KList<>(6D, 6D));
        HydrologySettings.SinkingRivers config = HydrologySettings.compile(hydrology, 1337L, 319, 0, 768).underground().sinkingRivers();
        for (long id = 0L; id < 60L; id++) {
            Descent descent = Descent.of(id, config, TOP, 100, RIVER);
            if (descent != null) {
                assertEquals("steps past the end count towards the drop", 28, TOP - descent.levelAt(descent.length()));
            }
        }
    }

    @Test
    public void lowGroundLimitsTheDrop() {
        HydrologySettings.SinkingRivers config = config();
        for (long id = 0L; id < 200L; id++) {
            Descent descent = Descent.of(id, config, TOP, TOP - config.drop().min() - 5, RIVER);
            if (descent != null) {
                assertTrue(descent.bottom() >= TOP - config.drop().min() - 5);
            }
        }
        assertNull(Descent.of(3L, config, TOP, TOP - config.drop().min() + 1, RIVER));
    }

    @Test
    public void shorterWayDrawsTheHallIn() {
        HydrologySettings.SinkingRivers config = config();
        Descent whole = Descent.of(9L, config, TOP, 100, RIVER);
        assertSame(whole, whole.within(whole.length()));
        Descent shorter = whole.within(whole.length() - 40f);
        assertEquals(whole.length() - 40f, shorter.length(), 0f);
        assertEquals(whole.length() - whole.hall(), shorter.length() - shorter.hall(), 0.01f);
        assertTrue(shorter.drop() <= whole.drop());
        for (Descent.Step step : shorter.steps()) {
            assertTrue(step.at() < shorter.hall());
        }
    }

    @Test
    public void smallDropsUseRapidsOnly() {
        IrisHydrology hydrology = new IrisHydrology();
        hydrology.getUnderground().getSinkingRivers().setDrop(new KList<>(8, 10));
        HydrologySettings.SinkingRivers config = HydrologySettings.compile(hydrology, 1337L, 319, 0, 768).underground().sinkingRivers();
        for (long id = 0L; id < 50L; id++) {
            for (Descent.Step step : Descent.of(id, config, TOP, 100, RIVER).steps()) {
                assertTrue("step at " + step.at(), step.at() < Descent.COVERED);
            }
        }
    }
}
