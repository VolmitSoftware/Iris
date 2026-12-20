package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.List;

import static art.arcane.iris.testsupport.PackCompatFixtures.region;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RegionSamplesTest {
    @Test
    @SuppressWarnings("unchecked")
    public void samplesLiveChunkCentersAndReportsBandsSeparatelyFromCounts() {
        Engine engine = mock(Engine.class);
        IrisComplex complex = mock(IrisComplex.class);
        IrisDimension dimension = mock(IrisDimension.class);
        ProceduralStream<IrisRegion> regions = mock(ProceduralStream.class);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(dimension);
        when(complex.getRegionStream()).thenReturn(regions);
        IrisRegion a = region("a");
        IrisRegion b = region("b");
        when(dimension.hasWeightedRegions()).thenReturn(true);
        when(dimension.getWeightedRegions(engine.getData())).thenReturn(new KList<>(
                new Weighted<>(a, 1), new Weighted<>(b, 1), new Weighted<>(a, 2)));
        when(regions.get(-8, 24)).thenReturn(a);
        when(regions.get(8, 24)).thenReturn(b);

        RegionSamples samples = new RegionSamples(engine);
        samples.sample(-1, 1);
        assertThrows(IllegalStateException.class, () -> samples.rows(2));
        samples.sample(0, 1);
        assertEquals(List.of(new RegionSamples.Row("a", 3, 75, 50),
                new RegionSamples.Row("b", 1, 25, 50)), samples.rows(2));
        verify(engine, never()).getRegion(anyInt(), anyInt());
    }
}
