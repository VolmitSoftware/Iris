package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

public class FloatingIslandSampleFingerprintTest {
    private static final int CHUNK_HEIGHT = 384;
    private static final long SEED = 4242L;
    private static final int SPAN = 480;
    private static final int STEP = 7;

    @Test
    public void singleEntryIslandsKeepTheirShape() {
        assertEquals(-3165282896629911517L, fingerprint(parent(false, noiseTopped())));
    }

    @Test
    public void warpedIslandsKeepTheirShape() {
        assertEquals(-7288305142830502571L, fingerprint(parent(false, warped())));
    }

    @Test
    public void carvedIslandsKeepTheirShape() {
        assertEquals(8427109362554305301L, fingerprint(parent(false, carved())));
    }

    @Test
    public void clampedIslandsKeepTheirShape() {
        assertEquals(-2153371860511268606L, fingerprint(parent(false, clamped())));
    }

    @Test
    public void pickedIslandsKeepTheirShape() {
        assertEquals(4684073203257129813L, fingerprint(parent(false, noiseTopped(), warped(), clamped())));
    }

    @Test
    public void mergedIslandsKeepTheirShape() {
        assertEquals(-4980334090679790894L, fingerprint(parent(true, noiseTopped(), carved(), clamped())));
    }

    private static IrisFloatingChildBiomes noiseTopped() {
        return new IrisFloatingChildBiomes().setBiome("").setTopShapeMode(TopShapeMode.NOISE).setFootprintThreshold(0.45D);
    }

    private static IrisFloatingChildBiomes warped() {
        return new IrisFloatingChildBiomes().setBiome("").setTopShapeMode(TopShapeMode.FLAT).setMaxTopHeight(12)
                .setWallWarpStyle(NoiseStyle.SIMPLEX.style()).setWallWarpAmplitude(6.0D);
    }

    private static IrisFloatingChildBiomes carved() {
        return new IrisFloatingChildBiomes().setBiome("").setTopShapeMode(TopShapeMode.NOISE).setBottomExponent(1.7D)
                .setCarveStyle(NoiseStyle.SIMPLEX.style()).setCarveThreshold(0.4D);
    }

    private static IrisFloatingChildBiomes clamped() {
        return new IrisFloatingChildBiomes().setBiome("").setTopShapeMode(TopShapeMode.FLAT).setMinAbsoluteY(180)
                .setMaxAbsoluteY(200).setMaxThickness(10).setFootprintThreshold(0.3D);
    }

    private static IrisBiome parent(boolean merged, IrisFloatingChildBiomes... entries) {
        return new IrisBiome().setMergeFloatingChildBiomes(merged).setFloatingChildBiomes(new KList<>(entries));
    }

    private static long fingerprint(IrisBiome parent) {
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        PackRuntime runtime = PackRuntime.forEngine(engine, engine.getData());
        FloatingIslandBoundarySampler boundary = new FloatingIslandBoundarySampler((x, z) -> parent);
        List<IrisFloatingChildBiomes> entries = parent.getFloatingChildBiomes();
        long hash = 17L;
        int accepted = 0;
        for (int wz = -SPAN; wz <= SPAN; wz += STEP) {
            for (int wx = -SPAN; wx <= SPAN; wx += STEP) {
                FloatingIslandSample sample = FloatingIslandSample.sample(parent, wx, wz, CHUNK_HEIGHT, SEED, runtime, boundary);
                if (sample == null) {
                    hash = hash * 31L + FloatingIslandSample.getLastReject();
                    continue;
                }
                accepted++;
                hash = hash * 31L + sample.islandBaseY;
                hash = hash * 31L + sample.thickness;
                hash = hash * 31L + sample.topIdx;
                hash = hash * 31L + sample.solidCount;
                hash = hash * 31L + Arrays.hashCode(sample.solidMask);
                hash = hash * 31L + entries.indexOf(sample.entry);
                hash = hash * 31L + entries.indexOf(sample.bottomEntry());
            }
        }
        assertTrue("no column held an island", accepted > 0);
        return hash * 31L + accepted;
    }
}
