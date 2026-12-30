package art.arcane.iris.generation.mantle;

import java.util.Arrays;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.testsupport.BoxLand;
import art.arcane.iris.testsupport.TestWaterCaves;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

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
    public void cavesListedEverywhereHaveNoEdgeInAnyColumn() {
        List<IrisCave> caves = List.of(cave("a", 0), cave("b", 1), cave("c", 2));
        Random random = new Random(91L);
        for (int run = 0; run < 40; run++) {
            List<List<IrisCave>> lists = new ArrayList<>();
            for (int list = 0; list < 3; list++) {
                lists.add(new ArrayList<>(caves.stream().filter(cave -> random.nextInt(4) > 0).toList()));
            }
            List<List<IrisCave>> field = new ArrayList<>();
            for (int cell = 0; cell < 22 * 22; cell++) field.add(lists.get(random.nextInt(60) < 58 ? 0 : 1 + random.nextInt(2)));
            Set<String> everywhere = NamedCaveCarving.listedEverywhere(field);
            for (IrisCave cave : caves) {
                boolean listed = field.stream().allMatch(list -> list.contains(cave));
                assertEquals(listed, everywhere.contains(cave.getLoadKey()));
                for (int column = 0; listed && column < 256; column++) {
                    int index = ((column >> 4) + 3) * 22 + (column & 15) + 3;
                    assertEquals(1, NamedCaveCarving.edgeWeight(field, index, 3, cave), 0);
                }
            }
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
        Engine engine = engine();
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
        var terrain = terrain(surface);
        var carving = new NamedCaveCarving(engine);
        var hits = new int[2][128];
        MatterCavern[] cells = new MatterCavern[128 * 256];
        for (int x = -64; x < 64; x += 16) {
            Arrays.fill(cells, null);
            carving.carve(x, 0, terrain, new Cells(cells),
                    new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            var prepared = carving.prepare(x, 0, terrain, new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            MatterCavern[] replayed = new MatterCavern[cells.length];
            prepared.accept(new Cells(replayed));
            assertArrayEquals(cells, replayed);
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
    public void pillarsStandWhereANoiseCaveOpenedTheRoomFirst() {
        Engine engine = engine();
        IrisCave hall = TestSettings.of(IrisCave.class, """
                {"seed":11,"cavern":{"coverage":0.6,"size":48,"height":30,"pillars":{"spacing":14,"thickness":5}},"depth":{"min":-40,"max":30}}
                """);
        hall.setLoadKey("hall");
        IrisBiome biome = new IrisBiome();
        biome.setCaveBindings(new CaveHost.Bindings(null, List.of(hall)));
        IrisBiome[] surface = new IrisBiome[256];
        Arrays.fill(surface, biome);
        var terrain = terrain(surface);
        int noiseBottom = 8;
        int noiseTop = 110;
        int standing = 0;
        int carriedOn = 0;
        int thinFoot = 0;
        for (int x = -64; x < 64; x += 16) {
            MatterCavern[] alone = new MatterCavern[128 * 256];
            new NamedCaveCarving(engine).carve(x, 0, terrain, new Cells(alone), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            MatterCavern[] joined = new MatterCavern[128 * 256];
            Arrays.fill(joined, noiseBottom * 256, (noiseTop + 1) * 256, new MatterCavern(true, "noise", (byte) 3));
            new NamedCaveCarving(engine).carve(x, 0, terrain, new Cells(joined), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            for (int column = 0; column < 256; column++) {
                for (int y = noiseBottom; y <= noiseTop; y++) {
                    int index = y * 256 + column;
                    if (alone[index] != null) assertNotNull("the hall stays open", joined[index]);
                    if (joined[index] != null) continue;
                    standing++;
                    boolean endsBelow = y == noiseBottom || joined[index - 256] == null || alone[index - 256] != null;
                    boolean endsAbove = y == noiseTop || joined[index + 256] == null || alone[index + 256] != null;
                    if (y == noiseBottom || y == noiseTop) carriedOn++;
                    if (!endsBelow || !endsAbove) thinFoot++;
                }
            }
        }
        assertTrue("pillars stand in the opened room", standing > 2_000);
        assertTrue("pillars carry on until they meet rock: " + carriedOn, carriedOn > 50);
        assertTrue("only the thin foot around a pillar ends in the open: " + thinFoot + " of " + standing, thinFoot < standing / 10);
    }

    @Test
    public void roomsAndPillarsBecomeRockAroundAWaterCave() {
        IrisCave hall = TestSettings.of(IrisCave.class, """
                {"seed":11,"cavern":{"coverage":0.6,"size":48,"height":30,"pillars":{"spacing":14,"thickness":5}},"depth":{"min":-40,"max":30}}
                """);
        hall.setLoadKey("hall");
        IrisBiome biome = new IrisBiome();
        biome.setCaveBindings(new CaveHost.Bindings(null, List.of(hall)));
        IrisBiome[] surface = new IrisBiome[256];
        Arrays.fill(surface, biome);
        List<WaterCave> water = List.of(TestWaterCaves.cave(5L, 0.4f, TestWaterCaves.straight(-90, 8f, 40, 55)));
        int closed = 0;
        int kept = 0;
        for (int x = -64; x < 64; x += 16) {
            WaterCaveCorridor corridor = WaterCaveCorridor.of(water, x >> 4, 0);
            MatterCavern[] dry = new MatterCavern[128 * 256];
            new NamedCaveCarving(engine()).carve(x, 0, terrain(surface), new Cells(dry), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            MatterCavern[] beside = new MatterCavern[128 * 256];
            for (int index = 0; index < beside.length; index++) {
                boolean opened = index >= 8 * 256 && index < 110 * 256 && corridor.openness(index >> 4 & 15, index >> 8, index & 15) > 0D;
                beside[index] = opened ? new MatterCavern(true, "noise", (byte) 3) : null;
            }
            new NamedCaveCarving(engine()).carve(x, 0, terrain(surface, corridor, null), new Cells(beside), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            for (int index = 0; index < dry.length; index++) {
                double openness = corridor.openness(index >> 4 & 15, index >> 8, index & 15);
                if (openness <= 0D) {
                    assertNull("open next to the water", beside[index]);
                    closed += dry[index] == null ? 0 : 1;
                } else if (openness >= 1D && dry[index] != null) {
                    assertNotNull("the hall closes away from the water", beside[index]);
                    kept++;
                }
            }
        }
        assertTrue("closed " + closed + ", kept " + kept, closed > 2_000 && kept > 2_000);
    }

    @Test
    public void roomsStaySixBlocksOfRockAwayFromLandOfAnotherDimension() {
        IrisCave hall = TestSettings.of(IrisCave.class, """
                {"seed":11,"cavern":{"coverage":0.6,"size":48,"height":30},"depth":{"min":-40,"max":30}}
                """);
        hall.setLoadKey("hall");
        IrisBiome biome = new IrisBiome();
        biome.setCaveBindings(new CaveHost.Bindings(null, List.of(hall)));
        IrisBiome[] surface = new IrisBiome[256];
        Arrays.fill(surface, biome);
        BoxLand land = new BoxLand(48, new BoxLand.Box(4, -200, 400, 200));
        LandRuntime runtime = mock(LandRuntime.class);
        when(runtime.plan()).thenReturn(land);
        int closed = 0;
        int kept = 0;
        for (int x = -64; x < 64; x += 16) {
            MatterCavern[] alone = new MatterCavern[128 * 256];
            new NamedCaveCarving(engine()).carve(x, 0, terrain(surface), new Cells(alone), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            MatterCavern[] beside = new MatterCavern[128 * 256];
            new NamedCaveCarving(engine()).carve(x, 0, terrain(surface, WaterCaveCorridor.NONE, CaveLandRoom.of(runtime, x >> 4, 0)), new Cells(beside),
                    new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            for (int index = 0; index < alone.length; index++) {
                int blockX = x + (index >> 4 & 15);
                if (blockX >= 4 - 6) {
                    assertNull("open at " + blockX, beside[index]);
                    closed += alone[index] == null ? 0 : 1;
                } else if (blockX < 4 - 16) {
                    assertEquals("away from the land at " + blockX, alone[index] == null, beside[index] == null);
                    kept += beside[index] == null ? 0 : 1;
                }
            }
        }
        assertTrue("closed " + closed + ", kept " + kept, closed > 2_000 && kept > 2_000);
    }

    @Test
    public void aPillarBiomePaintsOnlyTheAirAroundThePillars() {
        IrisCave hall = TestSettings.of(IrisCave.class, """
                {"seed":11,"biome":"hall","depth":{"min":-40,"max":30},"cavern":{"coverage":0.6,"size":48,"height":30,
                 "pillars":{"spacing":20,"thickness":5,"biome":"pillar","ring":3,"forms":[{"shape":"COLUMN"},{"shape":"ARCH"}]}}}
                """);
        hall.setLoadKey("hall");
        IrisBiome biome = new IrisBiome();
        biome.setCaveBindings(new CaveHost.Bindings(null, List.of(hall)));
        IrisBiome[] surface = new IrisBiome[256];
        Arrays.fill(surface, biome);
        MatterCavern[] cells = new MatterCavern[128 * 256];
        int[] painted = new int[2];
        for (int x = -64; x < 64; x += 16) {
            Arrays.fill(cells, null);
            new NamedCaveCarving(engine()).carve(x, 0, terrain(surface), new Cells(cells), new IrisDimensionCarvingResolver.State(), HeightBand.UNLIMITED);
            for (MatterCavern cell : cells) {
                if (cell != null) painted[cell.getCustomBiome().equals("pillar") ? 1 : 0]++;
            }
        }
        assertEquals(java.util.Set.of("hall", "pillar"), hall.biomes());
        assertTrue("room " + painted[0] + ", around pillars " + painted[1], painted[1] > 500 && painted[1] < painted[0]);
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

    private static Engine engine() {
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        when(engine.getData()).thenReturn(null);
        when(engine.getPackRuntime()).thenReturn(null);
        when(engine.getHeight()).thenReturn(128);
        when(engine.getWorld().minHeight()).thenReturn(-64);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        return engine;
    }

    private static NamedCaveCarving.Terrain terrain(IrisBiome[] surface) {
        return terrain(surface, WaterCaveCorridor.NONE, null);
    }

    private static NamedCaveCarving.Terrain terrain(IrisBiome[] surface, WaterCaveCorridor corridor, double[] landRoom) {
        int[] top = new int[256];
        Arrays.fill(top, 120);
        long[] wet = new long[256];
        Arrays.fill(wet, SurfaceFluidBoundaryPlan.boundary(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return new NamedCaveCarving.Terrain(top, wet, null, null, null, 0, new IrisRegion[256], surface, new IrisBiome[256],
                corridor, landRoom);
    }

    private record Cells(MatterCavern[] cells) implements CaveCellSink {
        @Override
        public void set(int localX, int y, int localZ, MatterCavern cell) {
            cells[y * 256 + localX * 16 + localZ] = cell;
        }

        @Override
        public MatterCavern cell(int localX, int y, int localZ) {
            return cells[y * 256 + localX * 16 + localZ];
        }

        @Override
        public void fill(int localX, int y, int localZ) {
            cells[y * 256 + localX * 16 + localZ] = null;
        }
    }
}
