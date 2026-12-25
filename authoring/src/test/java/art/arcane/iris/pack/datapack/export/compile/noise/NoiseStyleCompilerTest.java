package art.arcane.iris.pack.datapack.export.compile.noise;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.FieldEvaluator;
import art.arcane.iris.pack.datapack.export.ir.FieldValidator;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class NoiseStyleCompilerTest {
    private static final DataVersion TARGET = DataVersion.V26_3;
    private static final ExportCapabilities CAPABILITIES = ExportCapabilities.forTarget(TARGET);
    private static final long SEED = 1_234L;
    private static final CellularStyleLowering REJECTING = (style, salt, registry, capabilities) -> {
        throw new AssertionError("Smooth style " + style.getStyle() + " reached the cellular seam");
    };
    private static final NoiseStyleCompiler SMOOTH = new NoiseStyleCompiler(REJECTING);

    @Test
    public void cellularFamilyStylesGoThroughTheSeam() {
        Field marker = new Field.Const(0.25);
        List<NoiseStyle> seen = new ArrayList<>();
        NoiseStyleCompiler compiler = new NoiseStyleCompiler((style, salt, registry, capabilities) -> {
            seen.add(style.getStyle());
            return marker;
        });
        NoiseRegistry registry = new NoiseRegistry("iris_export");
        List<NoiseStyle> cellular = List.of(NoiseStyle.CELLULAR, NoiseStyle.CELLULAR_IRIS, NoiseStyle.NOWHERE_CELLULAR,
                NoiseStyle.SIMPLEX_CELLS, NoiseStyle.SIMPLEX_VASCULAR, NoiseStyle.STATIC, NoiseStyle.HEXAGON, NoiseStyle.VASCULAR,
                NoiseStyle.GLOB, NoiseStyle.CELLULAR_HEIGHT);
        for (NoiseStyle style : cellular) {
            assertSame(marker, compiler.compile(new IrisGeneratorStyle(style), 7L, registry, CAPABILITIES));
        }
        assertEquals(cellular, seen);
        assertTrue(registry.definitions().isEmpty());
    }

    @Test
    public void createdCompilerLowersCellularWithItsOwnNestedStyles() {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        NoiseRegistry registry = new NoiseRegistry("iris_export");
        IrisGeneratorStyle fracture = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setZoom(3.0).setMultiplier(9.0);
        IrisGeneratorStyle style = new IrisGeneratorStyle(NoiseStyle.CELLULAR_IRIS).setZoom(2.0).setFracture(fracture);
        style.setCellularFrequency(2.0);

        Field field = NoiseStyleCompiler.create(diagnostics).compile(style, 7L, registry, ExportCapabilities.forTarget(DataVersion.V26_3));

        FieldValidator.requireTwoDimensional(field, "cellular style");
        assertTrue(registry.definitions().toString(), registry.definitions().stream().anyMatch(definition -> definition.id().startsWith("style/")));
        assertTrue(diagnostics.toString(), diagnostics.stream().anyMatch(diagnostic -> diagnostic.limit() == ExportLimit.NOISE_STYLE));
    }

    @Test
    public void selectorStylesLowerCellValuesInQuadrants() {
        NoiseStyleCompiler compiler = NoiseStyleCompiler.create(new ArrayList<>());
        NoiseRegistry registry = new NoiseRegistry("iris_export");
        ExportCapabilities current = ExportCapabilities.forTarget(DataVersion.V26_3);
        IrisGeneratorStyle style = new IrisGeneratorStyle(NoiseStyle.CELLULAR_IRIS);

        Field terrain = compiler.compile(style, 7L, registry, current);
        Field selector = compiler.selectors().compile(style, 7L, registry, current);

        assertEquals(9, hashNoises(terrain));
        assertEquals(4, hashNoises(selector));
        assertSame(compiler.selectors(), compiler.selectors().selectors());
        StyleCompiler plain = (ignored, salt, ignoredRegistry, capabilities) -> new Field.Const(0.0);
        assertSame(plain, plain.selectors());
        assertSame(SMOOTH, SMOOTH.selectors());
    }

    @Test
    public void cellularizedStylesGoThroughTheSeam() {
        Field marker = new Field.Const(0.75);
        NoiseStyleCompiler compiler = new NoiseStyleCompiler((style, salt, registry, capabilities) -> marker);
        IrisGeneratorStyle style = new IrisGeneratorStyle(NoiseStyle.SIMPLEX);
        style.setCellularFrequency(2.0);
        assertSame(marker, compiler.compile(style, 7L, new NoiseRegistry("iris_export"), CAPABILITIES));
    }

    @Test
    public void smoothStylesStayTwoDimensional() {
        NoiseRegistry registry = new NoiseRegistry("iris_export");
        Field field = SMOOTH.compile(new IrisGeneratorStyle(NoiseStyle.NOWHERE), 7L, registry, CAPABILITIES);
        FieldValidator.requireTwoDimensional(field, "nowhere");
        assertEquals(3, registry.definitions().size());
    }

    @Test
    public void expressionStylesCompileTheirBaseNoiseAndAreReported() {
        IrisGeneratorStyle plain = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setFracture(new IrisGeneratorStyle(NoiseStyle.NOWHERE).setMultiplier(9.0));
        IrisGeneratorStyle expression = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setExpression("strata")
                .setFracture(new IrisGeneratorStyle(NoiseStyle.NOWHERE).setMultiplier(9.0).setExpression("ridges"));
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        NoiseStyleCompiler compiler = NoiseStyleCompiler.create(diagnostics);

        Field base = compiler.compile(plain, 7L, new NoiseRegistry("iris_export"), CAPABILITIES);
        Field field = compiler.compile(expression, 7L, new NoiseRegistry("iris_export"), CAPABILITIES);
        compiler.compile(expression, 8L, new NoiseRegistry("iris_export"), CAPABILITIES);

        assertEquals(base, field);
        assertEquals(List.of("Noise expression 'strata' is not exported; the base noise style SIMPLEX is used",
                "Noise expression 'ridges' is not exported; the base noise style NOWHERE is used"),
                diagnostics.stream().map(ExportDiagnostic::message).toList());
        assertTrue(diagnostics.stream().allMatch(diagnostic -> diagnostic.limit() == ExportLimit.NOISE_STYLE));
    }

    @Test
    public void everyNoiseStyleCompiles() {
        NoiseStyleCompiler compiler = NoiseStyleCompiler.create(new ArrayList<>());
        for (NoiseStyle style : NoiseStyle.values()) {
            Field field = compiler.compile(new IrisGeneratorStyle(style), 7L, new NoiseRegistry("iris_export"), CAPABILITIES);
            FieldValidator.requireTwoDimensional(field, style.name());
        }
    }

    @Test
    public void imageMapStylesCompileTheirBaseNoise() {
        IrisGeneratorStyle image = new IrisGeneratorStyle(NoiseStyle.SIMPLEX);
        image.setImageMap("heights");
        NoiseRegistry imageRegistry = new NoiseRegistry("iris_export");
        NoiseRegistry baseRegistry = new NoiseRegistry("iris_export");

        Field imageField = SMOOTH.compile(image, 7L, imageRegistry, CAPABILITIES);
        Field baseField = SMOOTH.compile(new IrisGeneratorStyle(NoiseStyle.SIMPLEX), 7L, baseRegistry, CAPABILITIES);

        assertEquals(baseField, imageField);
        assertEquals(baseRegistry.definitions(), imageRegistry.definitions());
    }

    @Test
    public void flatStyleIsConstant() {
        NoiseRegistry registry = new NoiseRegistry("iris_export");
        Field field = SMOOTH.compile(new IrisGeneratorStyle(NoiseStyle.FLAT), 7L, registry, CAPABILITIES);
        assertEquals(1.0, sample(field, registry, 31, -17), 0.0);
    }

    private static double sample(Field field, NoiseRegistry registry, int x, int z) {
        return FieldEvaluator.sample(field, registry.byReference(), SEED, TARGET, x, 0, z);
    }

    private static int hashNoises(Field root) {
        int count = 0;
        for (Field.Noise noise : FieldWalk.nodesOf(root, Field.Noise.class)) {
            if (noise.noiseId().endsWith(":" + CellHashNoise.NOISE_ID)) {
                count++;
            }
        }
        return count;
    }
}
