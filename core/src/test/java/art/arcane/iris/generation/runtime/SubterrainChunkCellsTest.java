package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.HeightBand;
import art.arcane.iris.pack.value.IrisRange;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class SubterrainChunkCellsTest {
    private static final int MINIMUM_Y = -64;

    @Test
    public void noRoomLiesOutsideTheHeightsNamedForItsColumn() {
        IrisSubterrainFeature feature = new IrisSubterrainFeature().setId("hall").setBiome("subterranean/hall")
                .setFamily(IrisSubterrainFamily.CENOTE).setProbability(1).setWorldYRange(new IrisRange(-64, 96))
                .setLength(64).setRadius(12).setHeight(24);
        SubterrainPlanner planner = new SubterrainPlanner(new SubterrainPlanner.Options(List.of(feature), 91L, MINIMUM_Y, 320, (x, z) -> "", B::getState));
        SubterrainPlan plan = planner.plansForBounds(-1024, -1024, 1024, 1024).getFirst();
        IrisBiome hall = new IrisBiome();
        Engine engine = mock(Engine.class);
        when(engine.getSubterrainBiome(anyInt(), anyInt(), anyInt())).thenReturn(hall);
        int rooms = 0;
        Set<Boolean> columns = new HashSet<>();
        for (int chunkX = (plan.bounds().minX() >> 4) - 24; chunkX <= plan.centerX() >> 4; chunkX++) {
            int chunkZ = plan.centerZ() >> 4;
            SubterrainChunkCells cells = SubterrainChunkCells.planned(engine, planner, chunkX, chunkZ, MINIMUM_Y);
            for (int column = 0; column < 256; column += 5) {
                int x = (chunkX << 4) + (column >> 4);
                int z = (chunkZ << 4) + (column & 15);
                HeightBand heights = cells.rooms(x, z);
                boolean any = false;
                for (int y = 0; y < 384; y++) {
                    boolean occupied = planner.sample(x, y + MINIMUM_Y, z).occupied();
                    assertEquals(occupied, cells.cell(x, y, z).occupied());
                    assertTrue(!occupied || heights.contains(y));
                    if (occupied) {
                        assertSame(hall, cells.biome(x, y, z));
                        rooms++;
                    } else {
                        assertNull(cells.biome(x, y, z));
                    }
                    any |= heights.contains(y);
                }
                columns.add(any);
            }
        }
        assertTrue(rooms + " blocks in rooms", rooms > 500);
        assertEquals("Columns with and without heights for rooms", Set.of(true, false), columns);
    }

    @Test
    public void withoutAPlannerNoHeightCanHoldARoomAndAForeignEngineIsAskedEverywhere() {
        Engine engine = mock(Engine.class);
        HeightBand none = SubterrainChunkCells.planned(engine, null, 0, 0, MINIMUM_Y).rooms(3, 4);
        HeightBand all = SubterrainChunkCells.delegated(engine).rooms(3, 4);
        for (int y = 0; y < 384; y++) {
            assertFalse(none.contains(y));
            assertTrue(all.contains(y));
        }
    }
}
