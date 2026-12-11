package art.arcane.iris.pack.datapack.export.compile.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.NoiseDef;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class WetlandSurfaceParityTest {
    private static final long WORLD_SEED = 7_331L;
    private static final int GRID = 24;
    private static final int STRIDE = 64;
    private static final double SHORE_HEIGHT = 3.0;
    private static final double EDGE = 1.0e-3;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    @Test
    public void landBasesMatchRuntimeAcrossTheFloorEdges() throws Exception {
        Set<String> bases = sweep(SelectionTestPacks.wetlands(temporaryFolder.newFolder("pack"), 1.5));

        assertEquals(Set.of("swamp", "plains", "bog"), bases);
    }

    @Test
    public void seaBasesBesideWetlandsMatchRuntime() throws Exception {
        Set<String> bases = sweep(SelectionTestPacks.wetlands(temporaryFolder.newFolder("pack"), 0.5));

        assertTrue(bases.toString(), bases.containsAll(Set.of("swamp", "plains", "bog", "ocean")));
    }

    @Test
    public void wetlandKeepsItsCodeDownToItsRoundedFloor() throws Exception {
        File pack = SelectionTestPacks.wetlands(temporaryFolder.newFolder("pack"), 1.5);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = BiomeDecisionCompilerTest.context(data);
            BiomeDecision decision = new BiomeDecisionCompiler(context.styles()).compile(context);
            Map<String, NoiseDef> noises = BiomeDecisionCompilerTest.noises(context);
            double fluid = context.dimensionDef().fluidHeight();
            int[] column = columnOf(decision.base(), noises, "swamp");

            assertEquals("swamp", biomeAt(decision.bind(new Field.Const(fluid - 3.5)), noises, column));
            assertEquals("swamp", biomeAt(decision.bind(new Field.Const(fluid)), noises, column));
            assertEquals("swamp", biomeAt(decision.bind(new Field.Const(fluid + 2.0)), noises, column));
            assertEquals("ocean", biomeAt(decision.bind(new Field.Const(fluid - 3.5 - EDGE)), noises, column));
        } finally {
            data.close();
        }
    }

    private Set<String> sweep(File pack) throws Exception {
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = BiomeDecisionCompilerTest.context(data);
            BiomeDecision decision = new BiomeDecisionCompiler(context.styles()).compile(context);
            Map<String, NoiseDef> noises = BiomeDecisionCompilerTest.noises(context);
            double fluid = context.dimensionDef().fluidHeight();
            IrisRegion region = region();
            IrisBiome ocean = data.getBiomeLoader().load("ocean").withInferredType(InferredType.SEA);
            IrisBiome beach = data.getBiomeLoader().load("beach").withInferredType(InferredType.SHORE);
            BiomeCodes high = decision.bind(new Field.Const(fluid + 100.0));
            Set<String> bases = new TreeSet<>();
            List<String> mismatches = new ArrayList<>();
            List<Double> heights = heights(fluid);
            List<BiomeCodes> bound = new ArrayList<>(heights.size());
            for (double height : heights) {
                bound.add(decision.bind(new Field.Const(height)));
            }
            for (int gridX = 0; gridX < GRID; gridX++) {
                for (int gridZ = 0; gridZ < GRID; gridZ++) {
                    int[] column = {gridX * STRIDE, gridZ * STRIDE};
                    String baseKey = biomeAt(decision.base(), noises, column);
                    bases.add(baseKey);
                    IrisBiome base = baseKey.equals("ocean") ? ocean : data.getBiomeLoader().load(baseKey).withInferredType(InferredType.LAND);
                    IrisBiome land = data.getBiomeLoader().load(biomeAt(high, noises, column)).withInferredType(InferredType.LAND);
                    for (int index = 0; index < heights.size(); index++) {
                        double height = heights.get(index);
                        String expected = resolve(height, base, region, column, fluid, land, ocean, beach).getLoadKey();
                        String actual = biomeAt(bound.get(index), noises, column);
                        if (!expected.equals(actual)) {
                            mismatches.add(baseKey + " at " + height + ": runtime " + expected + ", export " + actual);
                        }
                    }
                }
            }
            assertTrue(mismatches.size() + " mismatches, first " + mismatches.subList(0, Math.min(10, mismatches.size())), mismatches.isEmpty());
            return bases;
        } finally {
            data.close();
        }
    }

    private static List<Double> heights(double fluid) {
        List<Double> heights = new ArrayList<>();
        for (double offset = -8.0; offset <= 8.0; offset += 0.25) {
            heights.add(fluid + offset);
        }
        for (int floor : List.of(-3, -1, 0)) {
            double edge = fluid + floor - 0.5;
            heights.add(edge - EDGE);
            heights.add(edge + EDGE);
        }
        return heights;
    }

    private static IrisRegion region() {
        IrisRegion region = mock(IrisRegion.class);
        doReturn(SHORE_HEIGHT).when(region).getShoreHeight(anyDouble(), anyDouble());
        doReturn(SHORE_HEIGHT).when(region).getShoreHeightMin();
        doReturn(SHORE_HEIGHT).when(region).getShoreHeightMax();
        doReturn(0.0).when(region).getShoreMinimumWidth();
        return region;
    }

    private static IrisBiome resolve(double height, IrisBiome base, IrisRegion region, int[] column, double fluid, IrisBiome land, IrisBiome sea, IrisBiome shore) throws Exception {
        Method method = IrisComplex.class.getDeclaredMethod("resolveSurfaceBiome", double.class, IrisBiome.class, IrisRegion.class, double.class, double.class, double.class,
                ProceduralStream.class, ProceduralStream.class, ProceduralStream.class, ProceduralStream.class);
        method.setAccessible(true);
        return (IrisBiome) method.invoke(null, height, base, region, (double) column[0], (double) column[1], fluid,
                constant(land), constant(sea), constant(shore), null);
    }

    @SuppressWarnings("unchecked")
    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        ProceduralStream<IrisBiome> stream = mock(ProceduralStream.class);
        doReturn(biome).when(stream).get(anyDouble(), anyDouble());
        return stream;
    }

    private static int[] columnOf(BiomeCodes base, Map<String, NoiseDef> noises, String biome) {
        for (int gridX = 0; gridX < GRID; gridX++) {
            for (int gridZ = 0; gridZ < GRID; gridZ++) {
                int[] column = {gridX * STRIDE, gridZ * STRIDE};
                if (biome.equals(biomeAt(base, noises, column))) {
                    return column;
                }
            }
        }
        throw new AssertionError("No " + biome + " column in the sampled grid");
    }

    private static String biomeAt(BiomeCodes codes, Map<String, NoiseDef> noises, int[] column) {
        return BiomeDecisionCompilerTest.biomeAt(codes, noises, column[0], 100, column[1]);
    }
}
