package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.runtime.*;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CavePreviewTest {
    @Test public void isolatesPillarsAndNoiseWithoutAcquiringLiveChunks() throws Exception {
        IrisMatterSupport.ensureRegistered();
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        var data = mock(IrisData.class, RETURNS_DEEP_STUBS);
        var complex = mock(IrisComplex.class);
        var em = mock(EngineMantle.class, RETURNS_DEEP_STUBS);
        var mantle = em.getMantle();
        doReturn(null).when(mantle).getLoadedRegion(anyInt(), anyInt());
        var plate = new TectonicPlate<>(128, -1, -1, IrisEngineMantle.createRuntimeDataAdapter(data),
                IrisEngineMantle.createRuntimeHooks());
        var recorded = plate.getOrCreate(31, 31);
        recorded.flag(ReservedFlag.CARVED, true);
        new MantleCaveCellSink(recorded, 128).set(15, 4, 15, new MatterCavern(true, "", (byte) 3));
        doReturn(plate).when(mantle).getLoadedRegion(-1, -1);
        when(mantle.getWorldHeight()).thenReturn(128);
        when(engine.getMantle()).thenReturn(em);
        when(em.getEngine()).thenReturn(engine);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getHeight()).thenReturn(128);
        when(engine.getHeight(anyInt(),anyInt())).thenReturn(110);
        when(engine.getWorld()).thenReturn(IrisWorld.builder().minHeight(-64).maxHeight(64).build());
        when(engine.getDimension()).thenReturn(new IrisDimension());
        // The preview must not write to the generation metrics.
        when(engine.getData()).thenReturn(data);
        when(engine.getSeedManager()).thenReturn(mock(SeedManager.class));
        when(engine.getPackRuntime()).thenReturn(PackRuntime.forEngine(engine, data));
        when(engine.acquireGenerationLease(anyString())).thenReturn(GenerationSessionLease.noop());
        @SuppressWarnings("unchecked") ProceduralStream<Double> height = mock(ProceduralStream.class, withSettings().stubOnly());
        when(height.getDouble(anyDouble(),anyDouble())).thenReturn(110D);
        when(complex.getNaturalHeightStream()).thenReturn(height);
        var halls = TestSettings.of(IrisCave.class, """
                {"seed":1337,"biome":"ice","cavern":{"size":32,"height":24,"coverage":0.55,
                "pillars":{"spacing":14,"thickness":5}}}
                """);
        halls.setLoadKey("halls");
        when(data.getCaveLoader().load("halls")).thenReturn(halls);
        var result = CavePreview.sample(engine, -1,-28,4,"caves/halls",0);
        assertEquals(CavePreview.Comparison.UNAVAILABLE, result.comparison(0,0,0));
        assertEquals(CavePreview.Comparison.LOADED_ONLY, result.comparison(32, 0, 27));
        assertEquals(CavePreview.Comparison.SAME, result.comparison(31, 0, 27));
        assertEquals(-33,result.x0());
        assertEquals(-60,result.y0());
        int pillars = 0, openings = 0;
        for (int x=0;x<64;x++) for (int z=0;z<64;z++) for (int y=0;y<64;y++) {
            if (result.cell(x,y,z)==CavePreview.Cell.PILLAR) pillars++;
            if (result.cell(x,y,z)==CavePreview.Cell.OPEN) {
                assertEquals("ice",result.biome(x,y,z));
                openings++;
            }
        }
        assertTrue(pillars > 0 && openings > 0);
        var noise = TestSettings.of(IrisCave.class, "{\"noise\":{\"enabled\":true}}");
        when(data.getCaveLoader().load("noise")).thenReturn(noise);
        var base = CavePreview.sample(engine, -1,-28,4,"caves/noise",0);
        assertTrue(base.hasDensity());
        assertNotEquals(base.density(0,0,0),base.density(30,30,30),0);
        when(complex.allowsMantleChunkWrite(anyInt(), anyInt())).thenReturn(true);
        doReturn(art.arcane.iris.testsupport.FakeHydrology.disabled()).when(complex).getHydrologyRuntime();
        when(complex.getRegionStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getNaturalTrueBiomeStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getCaveBiomeStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getFluidStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(data.getCaveLoader().getPossibleKeys()).thenReturn(new String[0]);
        engine.getDimension().setCaveProfile(noise.noise());
        var combined = CavePreview.sample(engine, -1, -28, 4, CavePreview.COMBINED, 0);
        assertFalse(combined.hasDensity());
        assertEquals(CavePreview.Comparison.LOADED_ONLY, combined.comparison(32, 0, 27));
        verify(mantle, never()).useChunk(anyInt(),anyInt());
    }
}
