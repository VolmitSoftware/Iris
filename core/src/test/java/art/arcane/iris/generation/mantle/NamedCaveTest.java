package art.arcane.iris.generation.mantle;

import java.util.Arrays;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NamedCaveTest {
    private static IrisCave cave(String name, int priority) {
        IrisCave cave = TestSettings.of(IrisCave.class, "{\"tunnel\":{},\"priority\":" + priority + "}");
        cave.setLoadKey(name);
        return cave;
    }

    private static CaveHost host(CaveHost.Mode mode, IrisCave... caves) {
        CaveHost host = mock(CaveHost.class);
        when(host.getCaveMode()).thenReturn(mode);
        when(host.getCaveBindings()).thenReturn(new CaveHost.Bindings(null, List.of(caves)));
        return host;
    }

    @Test
    public void localRoomsTaperAcrossTheChunkHaloAndSharedShapesStayOpen() {
        var local = cave("local", 0);
        var shared = cave("shared", 1);
        var field = new java.util.ArrayList<List<IrisCave>>();
        for (int x = 0; x < 22; x++) {
            for (int z = 0; z < 22; z++) field.add(x >= 19 ? List.of(shared) : List.of(local, shared));
        }
        double last = 1;
        for (int x = 16; x < 19; x++) {
            int index = x * 22 + 8;
            double weight = NamedCaveCarving.edgeWeight(field, index, 3, local);
            assertTrue(weight > 0 && weight < last);
            assertEquals(1, NamedCaveCarving.edgeWeight(field, index, 3, shared), 0);
            last = weight;
        }
    }

    @Test
    public void priorityAndLocalOrderAreIndependentOfNeighboringLists() {
        var a = cave("a", 0);
        var b = cave("b", 0);
        var c = cave("c", 1);
        var base = host(CaveHost.Mode.ADD, a, b);
        assertSame(a, NamedCaveCarving.select(base).getFirst());
        assertSame(b, NamedCaveCarving.select(base, host(CaveHost.Mode.REPLACE, b, a)).getFirst());
        var order = NamedCaveCarving.select(base, null, host(CaveHost.Mode.ADD, c, a));
        assertEquals(List.of("c", "a", "b"), order.stream().map(IrisCave::getLoadKey).toList());
        assertTrue(NamedCaveCarving.select(base, host(CaveHost.Mode.DISABLE, c)).isEmpty());
    }

    @Test
    public void neighboringColumnsKeepTheirOwnWinnerAndAbsoluteLavaBoundary() {
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        when(engine.getData()).thenReturn(null);
        when(engine.getPackRuntime()).thenReturn(null);
        when(engine.getHeight()).thenReturn(128);
        when(engine.getWorld().minHeight()).thenReturn(-64);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        String recipe = """
                {"seed":11,"cavern":{"coverage":0.6,"size":32,"height":24},"depth":{"min":-50,"max":30},
                 "lavaLevel":-10,"biome":"%s"}
                """;
        IrisCave left = TestSettings.of(IrisCave.class, recipe.formatted("left"));
        IrisCave right = TestSettings.of(IrisCave.class, recipe.formatted("right"));
        left.setLoadKey("left");
        right.setLoadKey("right");
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        first.setCaveBindings(new CaveHost.Bindings(null, List.of(left, right)));
        second.setCaveBindings(new CaveHost.Bindings(null, List.of(right, left)));
        IrisBiome[] surface = new IrisBiome[256];
        Arrays.fill(surface, 0, 128, first);
        Arrays.fill(surface, 128, 256, second);
        int[] top = new int[256];
        Arrays.fill(top, 120);
        long[] wet = new long[256];
        Arrays.fill(wet, SurfaceFluidBoundaryPlan.boundary(Integer.MAX_VALUE, Integer.MAX_VALUE));
        var terrain = new NamedCaveCarving.Terrain(top, wet, null, null, null, 0,new IrisRegion[256], surface, new IrisBiome[256]);
        var carving = new NamedCaveCarving(engine);
        var hits = new int[2][128];
        MatterCavern[] cells = new MatterCavern[128 * 256];
        for (int x = -64; x < 64; x += 16) {
            Arrays.fill(cells, null);
            carving.carve(x, 0, terrain, (dx, y, dz, cell) -> cells[y * 256 + dx * 16 + dz] = cell,
                    new IrisDimensionCarvingResolver.State());
            for (int index = 0; index < cells.length; index++) {
                if (cells[index] == null) continue;
                int y = index / 256;
                int side = (index % 256) / 128;
                hits[side][y]++;
                assertTrue(y >= 14 && y <= 94);
                assertEquals(side == 0 ? "left" : "right", cells[index].getCustomBiome());
                assertEquals(y <= 54, cells[index].isLava());
            }
        }
        for (int[] side : hits) assertTrue(side[54] > 0 && side[55] > 0);
    }

    @Test
    public void sealedPoolAcrossChunkEdgeAgreesFromBothSidesAndRejectsLeaks() {
        var water = new MatterCavern(true, "blue", NamedCaveFluid.code(IrisCave.CaveFluid.WATER, true));
        var dry = new MatterCavern(true, "", (byte) 3);
        NamedCaveFluid.Terrain basin = (x,y,z) -> z == 0 && y == 12 && (x == 15 || x == 16) ? water : null;
        for (int start : List.of(15, 16)) {
            var result = NamedCaveFluid.resolve(water, start, 12, 0, basin);
            assertEquals(NamedCaveFluid.WATER, result.getLiquid());
            assertEquals("blue", result.getCustomBiome());
            assertEquals(3, NamedCaveFluid.resolve(water, start, 12, 0,
                    (x,y,z) -> x == 17 ? dry : basin.at(x,y,z)).getLiquid());
            assertEquals(3, NamedCaveFluid.resolve(water, start, 12, 0,
                    (x,y,z) -> x == 15 && y == 11 ? dry : basin.at(x,y,z)).getLiquid());
        }
        assertEquals(3, NamedCaveFluid.resolve(water, 0, 12, 0, (x,y,z) -> y == 12 ? water : null).getLiquid());
        for (var fluid : IrisCave.CaveFluid.values()) {
            var cell = new MatterCavern(true, "", NamedCaveFluid.code(fluid, true));
            assertTrue(NamedCaveFluid.requiresSupport(cell));
            assertEquals(NamedCaveFluid.code(fluid, false),
                    NamedCaveFluid.resolve(cell, 0, 10, 0, (x,y,z) -> null).getLiquid());
        }
    }
}
