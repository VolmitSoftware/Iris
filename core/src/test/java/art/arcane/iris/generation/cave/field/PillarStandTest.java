package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CavePillarShape;
import org.junit.Test;

import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PillarStandTest {
    @Test
    public void aHeightWorkedOutOnceServesEveryColumn() {
        for (CavePillarShape shape : CavePillarShape.values()) {
            SplittableRandom random = new SplittableRandom(shape.ordinal());
            for (int index = 0; index < 40; index++) {
                double floor = random.nextInt(4, 60);
                double height = random.nextDouble(2D, 60D);
                PillarStand.Choice choice = new PillarStand.Choice(span(random, 1D, 16D), span(random, 0.2D, 3D), span(random, 0.2D, 3D),
                        span(random, 0D, 0.5D), span(random, 0D, 1D));
                PillarStand stand = PillarStand.grown(shape, random.nextDouble(-90D, 90D), random.nextDouble(-90D, 90D), floor, height, choice, random.nextLong());
                for (int time = 0; time < 12; time++) {
                    double y = floor + random.nextInt(-12, (int) height + 14);
                    PillarStand.Level kept = stand.level(y);
                    for (int column = 0; column < 12; column++) {
                        double x = stand.x() + random.nextInt(-20, 21);
                        double z = stand.z() + random.nextInt(-20, 21);
                        assertEquals(shape.name(), stand.outside(x, y, z, 0D), stand.smoothOutside(x, z, kept), 0D);
                    }
                }
            }
        }
    }

    @Test
    public void noBlockFartherOutThanTheFarthestLiesAsNear() {
        for (CavePillarShape shape : CavePillarShape.values()) {
            SplittableRandom random = new SplittableRandom(100L + shape.ordinal());
            for (int index = 0; index < 400; index++) {
                double height = random.nextDouble(2D, 60D);
                PillarStand.Choice choice = new PillarStand.Choice(span(random, 1D, 16D), span(random, 0.2D, 3D), span(random, 0.2D, 3D),
                        span(random, 0D, 0.5D), span(random, 0D, 1D));
                PillarStand stand = PillarStand.grown(shape, 0D, 0D, 20D, height, choice, random.nextLong());
                for (int time = 0; time < 12; time++) {
                    PillarStand.Level level = stand.level(20D + random.nextInt(-12, (int) height + 14));
                    double outside = random.nextInt(3) == 0 ? 0D : random.nextDouble(0D, 7D);
                    double farthest = stand.farthest(level, outside);
                    for (int column = 0; column < 60; column++) {
                        double turn = random.nextDouble(0D, 2D * Math.PI);
                        double distance = random.nextDouble(0D, stand.reach() + 8D);
                        double nearest = stand.smoothOutside(level.axisX() + (Math.cos(turn) * distance), level.axisZ() + (Math.sin(turn) * distance), level);
                        if (nearest <= outside) {
                            assertTrue(shape + " " + distance + " lies past " + farthest, distance <= farthest + 1.0E-9D);
                        }
                    }
                }
            }
        }
    }

    private static PillarStand.Span span(SplittableRandom random, double from, double to) {
        double least = random.nextDouble(from, to);
        return new PillarStand.Span(least, random.nextDouble(least, to));
    }
}
