package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ReachTrendTest {
    private static final HydrologyTier TIER = new HydrologyTier("test", 0f, 1f, 8f, 1f, 0.4f, 1, true, 6, 2, 6, IrisBankStyle.SMOOTH,
            new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
    private static final int POINTS = 400;
    private static final float CREEK = 2.5f;
    private static final float POOL = 7f;

    @Test
    public void poolsBelowFallsLeaveTheValleyAsWideAsBefore() {
        float[] widths = new float[POINTS];
        Arrays.fill(widths, CREEK);
        for (int pool = 20; pool < POINTS; pool += 15) {
            widths[pool] = POOL;
        }
        ReachTrend trend = new ReachTrend(reach(widths));
        for (int point = 0; point < POINTS - 1; point++) {
            assertEquals("at " + point, CREEK, trend.valleyWidth(at(widths, point)), 1e-6D);
        }
    }

    @Test
    public void valleyGrowsSlowlyWithTheChannelAndNeverPastIt() {
        float[] widths = new float[POINTS];
        for (int point = 0; point < POINTS; point++) {
            widths[point] = point < POINTS / 2 ? CREEK : POOL;
        }
        ReachTrend trend = new ReachTrend(reach(widths));
        double before = CREEK;
        for (int point = 0; point < POINTS - 1; point++) {
            double width = trend.valleyWidth(at(widths, point));
            assertTrue("wider than the channel at " + point, width <= widths[point] + 1e-6D);
            assertTrue("jumps at " + point, Math.abs(width - before) < 0.2D);
            before = width;
        }
        assertEquals("the wide end", POOL, before, 1e-6D);
    }

    @Test
    public void irregularlySpacedValleyWidthsMatchTheFullWindowScan() {
        java.util.SplittableRandom random = new java.util.SplittableRandom(123);
        float[] widths = new float[POINTS];
        Reach reach = reach(widths);
        for (int i = 0; i < POINTS; i++) {
            widths[i] = (float) random.nextDouble(1, 20);
            if (i > 0) {
                reach.xs()[i] = reach.xs()[i - 1] + random.nextInt(6);
            }
        }
        ReachTrend trend = new ReachTrend(reach);
        double[] along = ReachTrend.along(reach);
        double[] minima = new double[POINTS];
        Arrays.fill(minima, Double.POSITIVE_INFINITY);
        for (int i = 0; i < POINTS; i++) {
            for (int j = 0; j < POINTS; j++) {
                if (Math.abs(along[i] - along[j]) <= 45) {
                    minima[i] = Math.min(minima[i], widths[j]);
                }
            }
        }
        for (int i = POINTS - 2; i >= 0; i--) {
            double sum = 0;
            double weights = 0;
            for (int j = 0; j < POINTS; j++) {
                double distance = Math.abs(along[i] - along[j]);
                if (distance <= 45) {
                    double weight = 1 - distance / 46;
                    sum += weight * minima[j];
                    weights += weight;
                }
            }
            assertEquals(sum / weights, trend.valleyWidth(at(widths, i)), 0D);
        }
    }

    private static ReachCursor.Choice at(float[] widths, int point) {
        ReachCursor.Choice choice = new ReachCursor.Choice();
        choice.offer(reach(widths), point, 0, 0D, 0D, point, 0D);
        return choice;
    }

    private static Reach reach(float[] widths) {
        float[] xs = new float[widths.length];
        int[] grade = new int[widths.length];
        float[] depth = new float[widths.length];
        ReachStyle[] style = new ReachStyle[widths.length];
        for (int point = 0; point < widths.length; point++) {
            xs[point] = point;
            grade[point] = 80;
            depth[point] = 2f;
            style[point] = ReachStyle.RUN;
        }
        return new Reach(1L, TIER, -1L, xs, new float[widths.length], grade, widths, depth, style, 100f);
    }
}
