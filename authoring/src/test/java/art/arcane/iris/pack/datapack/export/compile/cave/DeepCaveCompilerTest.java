package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.ir.CostClass;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DeepCaveCompilerTest {
    private static final Field SURFACE = new Field.Const(150.0);
    private static final int LAVA_HEIGHT = 2;
    private static final int LAVA_Y = CaveTestPacks.MIN_Y + LAVA_HEIGHT;
    private static final int FLUID_HEIGHT = 63;
    private static final int ZONE_Y = -58;
    private static final int ABOVE_LINE_Y = -40;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    @Test
    public void deepCavesStaySolidInFinalDensityAndOpenThroughTheMaterialPass() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0).setAllowLava(true), LAVA_HEIGHT, DataVersion.V26_3);

        Field opening = context.deepCaves().orElseThrow();
        assertTrue(sample(context, context.caves(), ZONE_Y) > 0.0);
        assertTrue(sample(context, context.caves(), DeepCaveCompiler.LAVA_LINE - 1) > 0.0);
        assertTrue(sample(context, context.caves(), DeepCaveCompiler.LAVA_LINE) <= 0.0);
        assertTrue(sample(context, context.caves(), ABOVE_LINE_Y) <= 0.0);
        assertTrue(sample(context, context.caves(), LAVA_Y) <= 0.0);
        assertEquals(1.0, sample(context, opening, ZONE_Y), 0.0);
        assertEquals(1.0, sample(context, opening, LAVA_Y + 1), 0.0);
        assertEquals(0.0, sample(context, opening, DeepCaveCompiler.LAVA_LINE), 0.0);
        assertEquals(0.0, sample(context, opening, ABOVE_LINE_Y), 0.0);
        assertEquals(0.0, sample(context, opening, LAVA_Y), 0.0);
        assertTrue(has(context, ExportLimit.DEEP_CAVE_LAYERS));
    }

    @Test
    public void solidDeepRockStaysClosed() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(-5.0).setAllowLava(true), LAVA_HEIGHT, DataVersion.V26_3);

        Field opening = context.deepCaves().orElseThrow();
        assertEquals(0.0, sample(context, opening, ZONE_Y), 0.0);
        assertTrue(sample(context, context.caves(), ZONE_Y) > 0.0);
    }

    @Test
    public void lavaFreeCavesOpenDownToTheFloor() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0), LAVA_HEIGHT, DataVersion.V26_3);

        Field opening = context.deepCaves().orElseThrow();
        assertEquals(1.0, sample(context, opening, CaveTestPacks.MIN_Y), 0.0);
        assertTrue(sample(context, context.caves(), CaveTestPacks.MIN_Y) > 0.0);
    }

    @Test
    public void lavaAboveTheLineLeavesCavesUnchanged() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0).setAllowLava(true), 20, DataVersion.V26_3);

        assertTrue(context.deepCaves().isEmpty());
        assertSame(context.caveField().orElseThrow(), context.caves());
        assertTrue(CaveTestPacks.caveField(context.caves()) instanceof Field.Grid);
        assertFalse(has(context, ExportLimit.DEEP_CAVE_LAYERS));
    }

    @Test
    public void cavesBelowTheLevelOfALavaSeaAreAir() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0).setAllowLava(true), lavaDimension(), DataVersion.V26_3, SURFACE);

        Field opening = context.deepCaves().orElseThrow();
        for (int y = LAVA_Y + 1; y <= FLUID_HEIGHT; y++) {
            assertEquals("lava fills the opening at Y " + y, 1.0, sample(context, context.caves(), y), 0.0);
            assertEquals("the cave is closed at Y " + y, 1.0, sample(context, opening, y), 0.0);
        }
        assertTrue(sample(context, context.caves(), LAVA_Y) <= 0.0);
        assertEquals(0.0, sample(context, opening, LAVA_Y), 0.0);
        assertTrue(sample(context, context.caves(), FLUID_HEIGHT + 1) <= 0.0);
        assertEquals(0.0, sample(context, opening, FLUID_HEIGHT + 1), 0.0);
    }

    @Test
    public void cavesKeepAWallUnderALavaSea() throws Exception {
        int floor = 30;
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0).setAllowSurfaceBreak(true).setSurfaceBreakNoiseThreshold(-1.0),
                lavaDimension(), DataVersion.V26_3, new Field.Const(floor));

        Field opening = context.deepCaves().orElseThrow();
        for (int y = floor - DeepCaveCompiler.SEA_WALL + 1; y <= floor; y++) {
            assertEquals("air under the lava sea at Y " + y, 0.0, sample(context, opening, y), 0.0);
            assertTrue("lava runs into the cave at Y " + y, sample(context, context.caves(), y) > 0.0);
        }
        assertEquals(1.0, sample(context, opening, floor - DeepCaveCompiler.SEA_WALL), 0.0);
    }

    @Test
    public void expensiveCavesNeverSitUnderEagerNodes() throws Exception {
        PackCompileContext context = compile(CaveTestPacks.constantProfile(5.0).setAllowLava(true), LAVA_HEIGHT, DataVersion.V26_3);

        for (Field root : List.of(context.caves(), context.deepCaves().orElseThrow())) {
            for (Field node : CaveTestPacks.nodes(root)) {
                for (Field child : CaveTestPacks.eagerChildren(node)) {
                    assertTrue(node.getClass().getSimpleName() + " evaluates an expensive child eagerly", child.cost() != CostClass.EXPENSIVE);
                }
            }
        }
    }

    private static JsonObject lavaDimension() {
        JsonObject dimension = CaveTestPacks.dimension(LAVA_HEIGHT);
        dimension.add("fluidPalette", JsonParser.parseString("{\"palette\": [{\"block\": \"minecraft:lava\"}]}"));
        return dimension;
    }

    private PackCompileContext compile(IrisCaveProfile profile, int lavaHeight, DataVersion target) throws Exception {
        return compile(profile, CaveTestPacks.dimension(lavaHeight), target, SURFACE);
    }

    private PackCompileContext compile(IrisCaveProfile profile, JsonObject dimension, DataVersion target, Field surface) throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack"), dimension,
                CaveTestPacks.region(List.of("cave-deep"), null), Map.of("cave-deep", profile));
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = ExportTestPacks.contextBuilder(data, target).styles(FakeCaveStyles.volumetric()).build();
            new DimensionStage().apply(context);
            context.setHeight(surface);
            context.setBiomeCodes(CaveTestPacks.codes(CaveTestPacks.xGradient(), List.of(new CaveTestPacks.CodeRange("cave-deep", -1.0, 1.0))));
            new CaveStage().apply(context);
            return context;
        } finally {
            data.close();
        }
    }

    private static double sample(PackCompileContext context, Field field, int y) {
        return CaveTestPacks.sample(field, context.noises(), 40, y, 40);
    }

    private static boolean has(PackCompileContext context, ExportLimit limit) {
        for (ExportDiagnostic diagnostic : context.diagnostics()) {
            if (diagnostic.limit() == limit) {
                return true;
            }
        }
        return false;
    }
}
