package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.noise.*;
import art.arcane.iris.generation.runtime.IrisEngineStreamType;
import art.arcane.iris.generation.runtime.IrisEngineValueType;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.Assert.*;

public class EndTerrainTest {
    @Test
    public void packChangesInvalidateEachSpecialization() throws Exception {
        assertEquals(14, MetalGraph.KEYS.length);
        for (String key : MetalGraph.KEYS) {
            try (var stream = getClass().getResourceAsStream("/iris/terrain/" + key.substring(4) + ".json")) {
                assertNotNull(stream);
                Map<String, IrisExpression> entries = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, IrisExpression>>() {}.getType());
                NoiseRuntime runtime = new Scope(entries);
                assertTrue(key, EndTerrain.matches(key, runtime));
                assertNotNull(getClass().getResource("/iris/terrain/" + key.substring(4) + ".cl"));
                assertTrue(MetalGraph.lookup(key).transforms().length > 0);
                entries.get("v/hq").setExpression("y*4+(-127)");
                assertFalse(key, EndTerrain.matches(key, runtime));
                entries.get("v/hq").setExpression("y*4+(-128)");
                assertTrue(key, EndTerrain.matches(key, runtime));
                entries.get(key + "/land").getFunctions().get(0).getStyleValue().setZoom(2);
                assertFalse(key, EndTerrain.matches(key, runtime));
            }
        }
    }

    @Test
    public void masksIncludeTheTopBitAndRecoverRunsAcrossWordBoundaries() {
        long[] packed = new long[13];
        for (int y = 0; y <= 384; y++) {
            if (y % 2 == 0 || y < 33 || y >= 95 && y <= 129) packed[y / 32] |= 1L << (y & 31);
        }
        Terrain3DColumn column = EndTerrain.unpack(packed, 0);
        assertNotNull(column);
        for (int y = 0; y <= 384; y++) {
            assertEquals(y % 2 == 0 || y < 33 || y >= 95 && y <= 129, column.isSolid(y));
        }
        assertEquals(384, column.topY());
        packed[3] |= Long.MIN_VALUE;
        assertNull(EndTerrain.unpack(packed, 0));
        assertNull(EndTerrain.unpack(new long[13], 0));
        packed[3] &= Long.MAX_VALUE;
        packed[12] |= 2;
        assertNull(EndTerrain.unpack(packed, 0));
    }

    @Test
    public void allProgramsAgreeWithTheirPackExpressions() throws Exception {
        for (String key : MetalGraph.KEYS) {
            try (var stream = getClass().getResourceAsStream("/iris/terrain/" + key.substring(4) + ".json")) {
                var type = new TypeToken<Map<String, IrisExpression>>() {};
                Scope runtime = new Scope(new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), type.getType()));
                IrisTerrain3D settings = new IrisTerrain3D().setAmplitude(128).setCrackDepth(128).setCrackWidth(32)
                        .setHorizontalScale(64).setVerticalScale(64).setCrackScale(64).setFluidFade(1).setFluidClearance(0)
                        .setMinimumSlope(0).setDensityStyle(new IrisGeneratorStyle().setExpression(key + "/land"))
                        .setCrackStyle(new IrisGeneratorStyle().setExpression(key + "/rift"));
                var options = new Terrain3DRuntime.Options(1337, 576, 0, runtime, true);
                var rng = new art.arcane.volmlib.util.math.RNG(0);
                CNG land = settings.getDensityStyle().createNoCache(rng, runtime);
                CNG rift = settings.getCrackStyle().createNoCache(rng, runtime);
                try (var field = EndTerrain.bind(settings, options, land::noiseFastSigned3D, rift::noiseFastSigned3D)) {
                    assertNotNull(key, field);
                    for (int y = 4; y <= 384; y += 4) {
                        double d = field.sample(-2112, y, -1136);
                        assertEquals(key, land.noiseFastSigned3D(-2112, y, -1136), EndTerrain.density(y, d), 1e-9);
                        assertEquals(key, rift.noiseFastSigned3D(-2112, y * 0.25, -1136), EndTerrain.cracks(y, d), 1e-9);
                    }
                }
                settings.getCrackStyle().setZoom(2);
                assertNull(EndTerrain.bind(settings, options, land::noiseFastSigned3D, rift::noiseFastSigned3D));
            }
        }
    }

    private static final class Scope extends NoiseRuntime {
        private final Map<String, IrisExpression> graph;

        Scope(Map<String, IrisExpression> graph) { this.graph = graph; }

        @Override protected IrisExpression loadExpression(String key) { return graph.get(key); }
        @Override protected long worldSeed() { return 1337L; }
        @Override protected ImageNoise loadImage(String key) { throw new AssertionError(key); }
        @Override protected CNG cached(CNG noise, StyleCache cache) { return noise; }
        @Override protected double engineValue(IrisEngineValueType type, String user) { throw new AssertionError(user); }
        @Override protected ProceduralStream<Double> engineStream(IrisEngineStreamType type, String user) {
            throw new AssertionError(user);
        }
    }
}
