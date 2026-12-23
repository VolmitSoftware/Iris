package art.arcane.iris.probe.cave;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CaveCensusMeasureTest {
    private static final int HEIGHT = 32;
    private static final int SURFACE = 30;
    private static final short ICE = 1;
    private static final short LUSH = 2;
    private static final short SHAPE = 1;

    private final CaveBlocks blocks = new CaveBlocks();
    private CaveVolume.Chunk chunk;

    @Before
    public void solidRock() {
        chunk = new CaveVolume.Chunk(0, 0, new int[HEIGHT << 8], new short[HEIGHT << 8], new short[HEIGHT << 8], new int[256]);
        Arrays.fill(chunk.blocks(), blocks.of("minecraft:stone").id());
        Arrays.fill(chunk.biomes(), ICE);
        Arrays.fill(chunk.surface(), SURFACE);
    }

    @Test
    public void aBoxRoomHasItsOwnHeadroomSpansAndSurfaces() {
        carve(4, 10, 5, 6, 14, 12, "minecraft:cave_air");
        CaveTally ice = measure().get((int) ICE);
        assertEquals(5, ice.headroom().percentile(0.5D));
        assertEquals(5, ice.headroom().max());
        assertEquals(24L, ice.headroom().count());
        assertEquals("3 along X and 8 along Z", List.of(3, 8), List.of(ice.spans().percentile(0.05D), ice.spans().max()));
        assertEquals(0L, ice.clippedSpans());
        assertEquals(120L, ice.open());
        assertEquals(120L, ice.carved());
        assertEquals(Map.of("stone", 24L), ice.floors().byName(blocks));
        assertEquals(Map.of("stone", 24L), ice.ceilings().byName(blocks));
        assertEquals(Map.of("stone", 110L), ice.walls().byName(blocks));
        assertEquals(Map.of((int) SHAPE, 120L), ice.sources());
    }

    @Test
    public void plantsStayOpenWhileWaterAndPillarsFillCarvedCells() {
        carve(4, 10, 5, 6, 14, 12, "minecraft:cave_air");
        set(4, 10, 5, "minecraft:fern");
        set(5, 10, 5, "minecraft:water[level=0]");
        for (int y = 10; y <= 14; y++) {
            set(6, y, 5, "minecraft:glowstone");
        }
        CaveTally ice = measure().get((int) ICE);
        assertEquals(120L, ice.carved());
        assertEquals(1L, ice.filled(CaveBlocks.Kind.DECOR));
        assertEquals(1L, ice.filled(CaveBlocks.Kind.FLUID));
        assertEquals(5L, ice.filled(CaveBlocks.Kind.SOLID));
        assertEquals("the fern does not end the run it stands in", 114L, ice.open());
        assertEquals(Map.of("fern", 1L, "water", 1L, "glowstone", 5L), ice.inside().byName(blocks));
        assertEquals("the water column keeps the four cells above it", 4, ice.headroom().percentile(0.01D));
        assertEquals(Map.of("glowstone", 15), ice.lights());
    }

    @Test
    public void spansThatReachTheEdgeOfTheAreaAreCountedAsClipped() {
        carve(0, 10, 5, 15, 10, 5, "minecraft:air");
        CaveTally ice = measure().get((int) ICE);
        assertEquals(16, ice.spans().max());
        assertEquals("the tunnel along X runs off both sides, its 16 crossings along Z do not", 1L, ice.clippedSpans());
        assertEquals(17L, ice.spans().count());
    }

    @Test
    public void openAirNothingCarvedIsNotACave() {
        for (int y = 10; y < 13; y++) {
            set(8, y, 8, "minecraft:air");
        }
        CaveTally ice = measure().get((int) ICE);
        assertEquals(0L, ice.open());
        assertEquals(0L, ice.headroom().count());
        assertTrue(ice.cells() > 0L);
    }

    @Test
    public void cellsBelongToTheBiomeAtTheirOwnDepth() {
        carve(4, 10, 5, 6, 14, 12, "minecraft:cave_air");
        for (int index = 12 << 8; index < chunk.biomes().length; index++) {
            chunk.biomes()[index] = LUSH;
        }
        Map<Integer, CaveTally> tallies = measure();
        assertEquals(48L, tallies.get((int) ICE).open());
        assertEquals(72L, tallies.get((int) LUSH).open());
        assertEquals("a run belongs to the biome at its middle", 24L, tallies.get((int) LUSH).headroom().count());
        assertEquals(0L, tallies.get((int) ICE).headroom().count());
        CaveTally all = new CaveTally();
        tallies.values().forEach(all::merge);
        assertEquals(120L, all.open());
        assertEquals(24L, all.headroom().count());
    }

    @Test
    public void lightDependsOnTheStateNotOnlyTheBlock() {
        assertEquals(14, blocks.of("minecraft:cave_vines[berries=true]").light());
        assertEquals(0, blocks.of("minecraft:cave_vines[berries=false]").light());
        assertEquals(0, blocks.of("minecraft:redstone_lamp[lit=false]").light());
        assertEquals(15, blocks.of("minecraft:redstone_lamp[lit=true]").light());
        assertEquals(CaveBlocks.Kind.SOLID, blocks.of("minecraft:muddy_mangrove_roots").kind());
        assertEquals(CaveBlocks.Kind.DECOR, blocks.of("minecraft:hanging_roots").kind());
        assertEquals(CaveBlocks.Kind.SOLID, blocks.of("minecraft:sea_lantern").kind());
        assertFalse(blocks.of("minecraft:snow[layers=8]").kind().open());
        assertEquals(0, blocks.of("minecraft:cave_air").id());
    }

    private Map<Integer, CaveTally> measure() {
        CaveVolume volume = new CaveVolume(0, 0, 0, HEIGHT, 0);
        volume.put(chunk);
        return CaveMeasure.measure(volume, blocks);
    }

    private void carve(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String state) {
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    set(x, y, z, state);
                    chunk.sources()[(y << 8) | (z << 4) | x] = SHAPE;
                }
            }
        }
    }

    private void set(int x, int y, int z, String state) {
        chunk.blocks()[(y << 8) | (z << 4) | x] = blocks.of(state).id();
    }
}
