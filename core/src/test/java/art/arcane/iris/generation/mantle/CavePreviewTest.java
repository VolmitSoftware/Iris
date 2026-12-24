package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.runtime.*;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.TestWaterCaves;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.matter.MatterCavern;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
        new MantleCaveCellSink(recorded, 128).set(15, 66, 15, new MatterCavern(true, "", (byte) 3));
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
        when(complex.getHeightStream()).thenReturn(height);
        when(complex.allowsMantleChunkWrite(anyInt(), anyInt())).thenReturn(true);
        var halls = TestSettings.of(IrisCave.class, """
                {"seed":1337,"biome":"ice","cavern":{"size":32,"height":24,"coverage":0.55,
                "pillars":{"spacing":14,"thickness":5}}}
                """);
        halls.setLoadKey("halls");
        when(data.getCaveLoader().load("halls")).thenReturn(halls);
        var result = CavePreview.sample(engine, -1,-28,4,"caves/halls",0);
        assertEquals(CavePreview.Comparison.UNAVAILABLE, result.comparison(0,0,0));
        assertEquals(CavePreview.Comparison.LOADED_ONLY, result.comparison(32, 62, 27));
        assertEquals(CavePreview.Comparison.SAME, result.comparison(31, 62, 27));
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
        var skinned = TestSettings.of(IrisCave.class, """
                {"seed":1337,"biome":"ice","cavern":{"size":32,"height":24,"coverage":0.55,
                "pillars":{"spacing":14,"thickness":5,"biome":"basalt","forms":[{"shape":"COLUMN"}]}}}
                """);
        skinned.setLoadKey("skinned");
        when(data.getCaveLoader().load("skinned")).thenReturn(skinned);
        assertEquals(Set.of("basalt"), pillarBiomes(CavePreview.sample(engine, -1, -28, 4, "caves/skinned", 0)));
        var noise = TestSettings.of(IrisCave.class, "{\"noise\":{\"enabled\":true}}");
        when(data.getCaveLoader().load("noise")).thenReturn(noise);
        var base = CavePreview.sample(engine, -1,-28,4,"caves/noise",0);
        assertTrue(base.hasDensity());
        assertNotEquals(base.density(0,0,0),base.density(30,30,30),0);
        var broken = TestSettings.of(IrisCave.class, """
                {"seed":1337,"cavern":{"size":48,"height":40,"coverage":0.9,
                "pillars":{"spacing":8,"thickness":4,"flare":1,"vertical":8}}}
                """);
        broken.setLoadKey("broken");
        when(data.getCaveLoader().load("broken")).thenReturn(broken);
        engine.getDimension().getDisabledComponents().add(ReservedFlag.LOOSE_ROCK);
        assertTrue(floatingPieces(CavePreview.sample(engine, -1, -28, 4, "caves/broken", 0)) > 0);
        engine.getDimension().getDisabledComponents().clear();
        assertEquals(0, floatingPieces(CavePreview.sample(engine, -1, -28, 4, "caves/broken", 0)));
        doReturn(art.arcane.iris.testsupport.FakeHydrology.disabled()).when(complex).getHydrologyRuntime();
        when(complex.getRegionStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getNaturalTrueBiomeStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getCaveBiomeStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(complex.getFluidStream()).thenReturn(mock(ProceduralStream.class, withSettings().stubOnly()));
        when(data.getCaveLoader().getPossibleKeys()).thenReturn(new String[0]);
        engine.getDimension().setCaveProfile(noise.noise());
        var combined = CavePreview.sample(engine, -1, -28, 4, CavePreview.COMBINED, 0);
        assertFalse(combined.hasDensity());
        assertEquals(CavePreview.Comparison.LOADED_ONLY, combined.comparison(32, 62, 27));
        WaterCave river = TestWaterCaves.cave(5L, 0f, TestWaterCaves.straight(-60, 4F, 30,
                50, 50, 50, 50, 50, 50, 50, 50, 50, 50, 50, 50, 50, 50, 36));
        HydrologyRuntime hydrology = mock(HydrologyRuntime.class);
        when(hydrology.waterCaves(anyInt(), anyInt(), anyInt())).thenReturn(List.of(river));
        when(hydrology.raster(anyInt(), anyInt())).thenReturn(ChunkWaterRaster.EMPTY);
        doReturn(hydrology).when(complex).getHydrologyRuntime();
        NativeBlockState water = mock(NativeBlockState.class);
        when(water.key()).thenReturn("minecraft:water");
        when(water.withProperty(anyString(), anyString())).thenReturn(water);
        when(complex.resolveWaterFluid(anyString(), anyInt(), anyInt())).thenReturn(water);
        assertEquals(CavePreview.Cell.ROCK, CavePreview.sample(engine, -1, -28, 4, CavePreview.COMBINED, 0).cell(3, 46, 32));
        engine.getDimension().setHydrology(new IrisHydrology().setEnabled(true));
        CavePreview flooded = CavePreview.sample(engine, -1, -28, 4, CavePreview.COMBINED, 0);
        assertEquals(CavePreview.Cell.WATER, flooded.cell(3, 46, 32));
        assertEquals(CavePreview.Cell.OPEN, flooded.cell(3, 48, 32));
        assertEquals(CavePreview.Cell.WATER, flooded.cell(60, 32, 32));
        assertEquals(CavePreview.Cell.OPEN, flooded.cell(60, 36, 32));
        assertEquals("A fall joins the two levels", 1, connectedWaters(flooded));
        verify(mantle, never()).useChunk(anyInt(),anyInt());
    }

    private static int connectedWaters(CavePreview sample) {
        int size = CavePreview.SIZE;
        boolean[] seen = new boolean[size * size * size];
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        int bodies = 0;
        for (int start = 0; start < seen.length; start++) {
            if (seen[start] || sample.cell(start % size, start / size % size, start / size / size) != CavePreview.Cell.WATER) continue;
            bodies++;
            seen[start] = true;
            ArrayDeque<Integer> left = new ArrayDeque<>(List.of(start));
            while (!left.isEmpty()) {
                int at = left.poll();
                for (int[] step : steps) {
                    int x = at % size + step[0], y = at / size % size + step[1], z = at / size / size + step[2];
                    if (x < 0 || y < 0 || z < 0 || x >= size || y >= size || z >= size) continue;
                    int next = (z * size + y) * size + x;
                    if (!seen[next] && sample.cell(x, y, z) == CavePreview.Cell.WATER) {
                        seen[next] = true;
                        left.add(next);
                    }
                }
            }
        }
        return bodies;
    }

    private static Set<String> pillarBiomes(CavePreview sample) {
        Set<String> found = new HashSet<>();
        for (int x = 0; x < 64; x++) for (int z = 0; z < 64; z++) for (int y = 0; y < 64; y++) {
            if (sample.cell(x, y, z) == CavePreview.Cell.PILLAR) found.add(sample.biome(x, y, z));
        }
        return found;
    }

    /** Rock pieces narrow enough to open that touch no side of the sample. */
    private static int floatingPieces(CavePreview sample) {
        int size = CavePreview.SIZE;
        boolean[] seen = new boolean[size * size * size];
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        int pieces = 0;
        for (int start = 0; start < seen.length; start++) {
            if (seen[start] || !solid(sample, start)) continue;
            seen[start] = true;
            ArrayDeque<Integer> left = new ArrayDeque<>(List.of(start));
            int[] low = {size, size};
            int[] high = {0, 0};
            boolean edge = false;
            while (!left.isEmpty()) {
                int at = left.poll();
                int[] place = {at % size, at / size % size, at / size / size};
                low[0] = Math.min(low[0], place[0]);
                high[0] = Math.max(high[0], place[0]);
                low[1] = Math.min(low[1], place[2]);
                high[1] = Math.max(high[1], place[2]);
                for (int[] step : steps) {
                    int x = place[0] + step[0], y = place[1] + step[1], z = place[2] + step[2];
                    if (x < 0 || y < 0 || z < 0 || x >= size || y >= size || z >= size) {
                        edge = true;
                        continue;
                    }
                    int next = (z * size + y) * size + x;
                    if (!seen[next] && solid(sample, next)) {
                        seen[next] = true;
                        left.add(next);
                    }
                }
            }
            if (!edge && high[0] - low[0] < LooseRock.WIDTH && high[1] - low[1] < LooseRock.WIDTH) pieces++;
        }
        return pieces;
    }

    private static boolean solid(CavePreview sample, int at) {
        int size = CavePreview.SIZE;
        CavePreview.Cell cell = sample.cell(at % size, at / size % size, at / size / size);
        return cell == CavePreview.Cell.ROCK || cell == CavePreview.Cell.PILLAR;
    }
}
