package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

public class LandStreamsTest {
    private static final int SIDE = 200;

    @Test
    public void plansKnowTheGroundWithoutFinishedChunks() {
        SampleLand land = new SampleLand((blockX, blockZ) -> blockX % 5 - 2);
        SampleLand unfinished = spy(land);
        AssertionError asked = new AssertionError("A plan asked for a finished chunk");
        doThrow(asked).when(unfinished).columns(anyInt(), anyInt());
        doThrow(asked).when(unfinished).chunk(any(), anyInt(), anyInt());
        LandStreams finished = streams(land, false);
        LandStreams planning = streams(unfinished, true);
        int columns = 0;
        for (int blockX = -SIDE; blockX < SIDE; blockX += 3) {
            for (int blockZ = -SIDE; blockZ < SIDE; blockZ += 3) {
                String where = blockX + " " + blockZ;
                assertEquals(where, finished.ground(blockX, blockZ), planning.ground(blockX, blockZ), 0D);
                assertSame(where, finished.biome(blockX, blockZ), planning.biome(blockX, blockZ));
                columns += land.owner(blockX, blockZ) == LandPlan.IRIS ? 0 : 1;
            }
        }
        assertTrue(columns + "", columns > 500);
    }

    @Test
    public void theServerThreadWaitsForNoGround() {
        SampleLand land = spy(new SampleLand((blockX, blockZ) -> 7));
        doReturn(false).when(land).isMade(anyInt(), anyInt());
        doReturn(99D).when(land).irisHeight(anyInt(), anyInt(), anyDouble());
        AtomicBoolean isServer = new AtomicBoolean();
        LandStreams streams = streams(land, false, isServer::get);
        double finished = streams.ground(SampleLand.LOW_X, 20);
        assertEquals(99D - SampleLand.MIN_Y, streams.bent(-1D, 20D, 40D), 0D);
        long revision = ProvisionalSampling.revision();

        isServer.set(true);
        clearInvocations(land);
        assertEquals(finished - 7D, streams.ground(SampleLand.LOW_X, 20), 0D);
        assertEquals(40D, streams.bent(-1D, 20D, 40D), 0D);
        assertEquals(62D, streams.waterHead(SampleLand.LOW_X, 20), 0D);
        assertNotNull(streams.biome(SampleLand.LOW_X, 20));
        verify(land, never()).columns(anyInt(), anyInt());
        verify(land, never()).shift(anyInt(), anyInt());
        verify(land, never()).irisHeight(anyInt(), anyInt(), anyDouble());
        assertEquals("no cache may keep the answers", revision + 4, ProvisionalSampling.revision());

        doReturn(true).when(land).isMade(anyInt(), anyInt());
        assertEquals(finished, streams.ground(SampleLand.LOW_X, 20), 0D);
        assertEquals(99D - SampleLand.MIN_Y, streams.bent(-1D, 20D, 40D), 0D);
        assertEquals(revision + 4, ProvisionalSampling.revision());
    }

    private static LandStreams streams(LandRuntime land, boolean planning) {
        return streams(land, planning, () -> false);
    }

    private static LandStreams streams(LandRuntime land, boolean planning, BooleanSupplier serverThread) {
        IrisRegion region = new IrisRegion();
        IrisBiome biome = new IrisBiome();
        ProceduralStream<IrisBiome> biomes = ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome));
        ProceduralStream<IrisRegion> regions = ProceduralStream.of((x, z) -> region, Interpolated.of(value -> 0D, value -> region));
        return new LandStreams(land, null, new LandStreams.Shown(regions, biomes, biomes, biomes, biomes, biomes), new LandStreams.World(SampleLand.MIN_Y, 320, 62D), planning, serverThread);
    }
}
