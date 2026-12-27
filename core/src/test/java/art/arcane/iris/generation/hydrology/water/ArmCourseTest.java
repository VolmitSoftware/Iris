package art.arcane.iris.generation.hydrology.water;

import org.junit.Test;

import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ArmCourseTest {
    @Test
    public void aWaterBlocksTheArmUpToTheLastPointItTouches() {
        SplittableRandom random = new SplittableRandom(71L);
        int blocked = 0;
        for (int arm = 0; arm < 60; arm++) {
            int points = 2 + random.nextInt(80);
            float[] xs = new float[points];
            float[] zs = new float[points];
            float[] widths = new float[points];
            float[] distance = new float[points];
            xs[0] = random.nextInt(-4000, 4000);
            zs[0] = random.nextInt(-4000, 4000);
            for (int point = 0; point < points; point++) {
                widths[point] = (float) random.nextDouble(1D, 9D);
                if (point > 0) {
                    xs[point] = xs[point - 1] + (float) random.nextDouble(-6D, 8D);
                    zs[point] = zs[point - 1] + (float) random.nextDouble(-7D, 6D);
                    distance[point] = distance[point - 1] + (float) Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
                }
            }
            ArmCourse course = new ArmCourse(xs, zs, widths, distance);
            for (int water = 0; water < 400; water++) {
                float x = xs[0] + (float) random.nextDouble(-120D, 120D);
                float z = zs[0] + (float) random.nextDouble(-120D, 120D);
                float radius = (float) random.nextDouble(1D, 40D);
                float expected = 0f;
                for (int point = 0; point < points; point++) {
                    float gap = widths[point] + radius;
                    float dx = xs[point] - x;
                    float dz = zs[point] - z;
                    if (dx * dx + dz * dz < gap * gap) {
                        expected = distance[point] + radius + widths[point];
                    }
                }
                assertEquals(expected, course.blocked(x, z, radius), 0f);
                blocked += expected > 0f ? 1 : 0;
            }
        }
        assertTrue("blocked " + blocked, blocked > 1000);
    }
}
