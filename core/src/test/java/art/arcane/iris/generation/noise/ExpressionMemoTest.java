package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.IrisEngineStreamType;
import art.arcane.iris.generation.runtime.IrisEngineValueType;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ExpressionMemoTest {
    private static final int LEVELS = 10;

    @Test
    public void anExpressionReadByManyOthersIsEvaluatedOncePerPoint() {
        Scope scope = new Scope(IrisExpression::new);
        scope.put("level-0", "photo", photo());
        for (int level = 1; level <= LEVELS; level++) {
            scope.put("level-" + level, "left + right", expression("left", "level-" + (level - 1)), expression("right", "level-" + (level - 1)));
        }
        ExpressionRuntime top = scope.runtime("level-" + LEVELS);
        RNG rng = new RNG(17L);

        assertEquals((3D + 5D) * (1 << LEVELS), top.evaluate(rng, 3D, 5D), 0D);
        assertEquals(1, scope.photosRead);
        assertEquals((4D + 5D) * (1 << LEVELS), top.evaluate(rng, 4D, 5D), 0D);
        assertEquals((3D + 5D) * (1 << LEVELS), top.evaluate(rng, 3D, 5D), 0D);
        assertEquals("only a new point is read", 2, scope.photosRead);
    }

    @Test
    public void callersShareWhatTheirSeedDoesNotChange() {
        Scope scope = new Scope(IrisExpression::new);
        scope.put("ground", "rolled + folded(x, z)", noise("rolled", new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setSeed(4L)));
        scope.expressions.get("ground").setFunctions(new KList<>(new IrisExpressionFunction().setName("folded")
                .setStyleValue(new IrisGeneratorStyle(NoiseStyle.IRIS).setSeed(9L).setFracture(new IrisGeneratorStyle(NoiseStyle.SIMPLEX)))));
        scope.put("own", "rolled", noise("rolled", new IrisGeneratorStyle(NoiseStyle.SIMPLEX)));
        double ground = scope.runtime("ground").evaluate(new RNG(1L), 30.5D, 7D, -12.25D);
        double own = scope.runtime("own").evaluate(new RNG(1L), 30.5D, 7D, -12.25D);
        int rolled = scope.worldSeedsRead;

        for (long seed = 2L; seed < 40L; seed++) {
            assertEquals(ground, scope.runtime("ground").evaluate(new RNG(seed), 30.5D, 7D, -12.25D), 0D);
            assertNotEquals(own, scope.runtime("own").evaluate(new RNG(seed), 30.5D, 7D, -12.25D), 0D);
        }
        assertEquals("no caller builds its own generators", rolled, scope.worldSeedsRead);
    }

    @Test
    public void aColumnReadsWhatDoesNotUseItsHeightOnce() {
        Scope scope = new Scope(IrisExpression::new);
        scope.put("flat", "photo(x, z)");
        scope.expressions.get("flat").setFunctions(new KList<>(new IrisExpressionFunction().setName("photo").setStyleValue(new IrisGeneratorStyle().setImageMap("photo"))));
        scope.put("column", "flat + y", expression("flat", "flat"));
        scope.put("deep", "photo", photo());
        RNG rng = new RNG(17L);

        for (int y = -64; y < 64; y++) {
            assertEquals(3D + 5D + y, scope.runtime("column").evaluate(rng, 3D, y, 5D), 0D);
        }
        assertEquals(1, scope.photosRead);
        for (int y = -64; y < 64; y++) {
            assertEquals("noise reads the height by itself", 3D + 5D + y, scope.runtime("deep").evaluate(rng, 3D, y, 5D), 0D);
        }
    }

    @Test
    public void whatReadsTheEngineIsReadEveryTime() {
        Scope scope = new Scope(IrisExpression::new);
        scope.put("height", "ground", new IrisExpressionLoad().setName("ground").setEngineStreamValue(IrisEngineStreamType.HEIGHT));
        scope.put("above", "height + 100", expression("height", "height"));

        assertEquals(101D, scope.runtime("above").evaluate(new RNG(17L), 3D, 5D), 0D);
        assertEquals(102D, scope.runtime("above").evaluate(new RNG(17L), 3D, 5D), 0D);
    }

    @Test
    public void rememberedValuesEqualTheOnesOfAPlainEvaluation() {
        Scope remembering = filled(new Scope(IrisExpression::new));
        // A subclass can do anything, so nothing below it is remembered or shared.
        Scope plain = filled(new Scope(() -> new IrisExpression() {
        }));
        Random random = new Random(91L);
        for (int sample = 0; sample < 6000; sample++) {
            long seed = random.nextInt(3);
            double x = random.nextInt(24) * 0.5D - 6D;
            double y = random.nextInt(24) * 0.5D - 6D;
            double z = random.nextInt(4) == 0 ? -0D : random.nextInt(24) * 0.5D - 6D;
            String key = "e-" + random.nextInt(remembering.expressions.size());
            assertEquals(key, bits(plain.runtime(key).evaluate(new RNG(seed), x, y, z)), bits(remembering.runtime(key).evaluate(new RNG(seed), x, y, z)));
            assertEquals(key, bits(plain.runtime(key).evaluate(new RNG(seed), x, z)), bits(remembering.runtime(key).evaluate(new RNG(seed), x, z)));
        }
    }

    private static Scope filled(Scope scope) {
        IrisGeneratorStyle warped = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setOctaves(3).setFracture(new IrisGeneratorStyle(NoiseStyle.IRIS).setMultiplier(9D));
        List<List<IrisExpressionLoad>> variables = List.of(
                List.of(),
                List.of(noise("a", new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setSeed(4L).setZoom(0.3D)), new IrisExpressionLoad().setName("b").setStaticValue(2D)),
                List.of(noise("a", warped), expression("b", "e-0")),
                List.of(expression("a", "e-1"), expression("b", "e-0")),
                List.of(expression("a", "e-3"), expression("b", "e-1")),
                List.of(expression("a", "e-2"), noise("b", new IrisGeneratorStyle().setExpression("e-4").setZoom(1.7D).setExponent(1.5D))),
                List.of(noise("a", new IrisGeneratorStyle().setExpression("e-1").setCellularFrequency(0.4D)), noise("b", new IrisGeneratorStyle().setExpression("e-0").setFracture(warped))),
                List.of(expression("a", "e-5"), expression("b", "e-6")),
                List.of(expression("a", "e-0"), noise("b", new IrisGeneratorStyle().setExpression("e-2").setSeed(8L))));
        List<String> formulas = List.of("abs(x) + z / 3", "a * b + x", "a - b", "max(a, b) + sin(y)", "a + b * z", "a + b", "a - 2 * b", "a / (1 + abs(b))", "a + b");
        for (int index = 0; index < formulas.size(); index++) {
            scope.put("e-" + index, formulas.get(index), variables.get(index).toArray(IrisExpressionLoad[]::new));
        }
        return scope;
    }

    private static long bits(double value) {
        return Double.doubleToRawLongBits(value);
    }

    private static IrisExpressionLoad photo() {
        return noise("photo", new IrisGeneratorStyle().setImageMap("photo"));
    }

    private static IrisExpressionLoad expression(String name, String key) {
        return noise(name, new IrisGeneratorStyle().setExpression(key));
    }

    private static IrisExpressionLoad noise(String name, IrisGeneratorStyle style) {
        return new IrisExpressionLoad().setName(name).setStyleValue(style);
    }

    private static final class Scope extends NoiseRuntime {
        private final Map<String, IrisExpression> expressions = new HashMap<>();
        private final Supplier<IrisExpression> blank;
        private int photosRead;
        private int worldSeedsRead;
        private int heightsRead;

        private Scope(Supplier<IrisExpression> blank) {
            this.blank = blank;
        }

        private void put(String key, String formula, IrisExpressionLoad... variables) {
            expressions.put(key, blank.get().setExpression(formula).setVariables(new KList<>(variables)));
        }

        private ExpressionRuntime runtime(String key) {
            return expression(expressions.get(key));
        }

        @Override
        protected long worldSeed() {
            worldSeedsRead++;
            return 1337L;
        }

        @Override
        protected IrisExpression loadExpression(String key) {
            return expressions.get(key);
        }

        @Override
        protected ImageNoise loadImage(String key) {
            ImageNoise photo = mock(ImageNoise.class);
            when(photo.getContentHash()).thenReturn(key);
            when(photo.noise(anyDouble(), anyDouble())).thenAnswer(call -> {
                photosRead++;
                return call.<Double>getArgument(0) + call.<Double>getArgument(1);
            });
            when(photo.noise(anyDouble(), anyDouble(), anyDouble())).thenAnswer(call -> {
                photosRead++;
                return call.<Double>getArgument(0) + call.<Double>getArgument(1) + call.<Double>getArgument(2);
            });
            return photo;
        }

        @Override
        protected CNG cached(CNG noise, StyleCache cache) {
            return noise;
        }

        @Override
        protected double engineValue(IrisEngineValueType type, String user) {
            throw new AssertionError(user);
        }

        @Override
        protected ProceduralStream<Double> engineStream(IrisEngineStreamType type, String user) {
            return ProceduralStream.ofDouble((x, z) -> ++heightsRead);
        }
    }
}
