package art.arcane.iris.generation.land;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SampleLandTest {
    private final SampleLand sample = new SampleLand();
    private final BlockStates states = sample.land().source().states();

    @Test
    public void heightsFitTheBlocks() {
        for (int chunkX = 0; chunkX <= 8; chunkX++) {
            LandBlocks blocks = sample.chunk(sample.land(), chunkX, 2);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int surface = blocks.minY() + blocks.height();
                    while (states.isAir(blocks.block(x, surface - 1, z))) {
                        surface--;
                    }
                    int floor = surface;
                    while (!states.blocksMotion(blocks.block(x, floor - 1, z))) {
                        floor--;
                    }
                    assertEquals(surface, blocks.surface(x, z));
                    assertEquals(floor, blocks.floor(x, z));
                    LandColumn column = sample.column(sample.land(), chunkX * 16 + x, 32 + z);
                    assertEquals(surface, column.surface());
                    assertEquals(floor, column.floor());
                }
            }
        }
    }

    @Test
    public void columnsAreTheMovedGround() {
        SampleLand bent = new SampleLand((blockX, blockZ) -> blockX < 16 ? 5 : 0);
        LandColumns pond = bent.columns(SampleLand.POND_X / 16, SampleLand.POND_Z / 16);
        int x = SampleLand.POND_X % 16;
        int z = SampleLand.POND_Z % 16;
        assertEquals(64, pond.ground(x, z));
        assertEquals(67, pond.top(x, z));
        assertEquals(67, pond.fluid(x, z));
        LandBlocks blocks = bent.chunk(bent.land(), SampleLand.POND_X / 16, SampleLand.POND_Z / 16);
        assertEquals("minecraft:gravel", states.name(blocks.block(x, pond.ground(x, z) - SampleLand.OFFSET, z)));
        LandColumns sea = bent.columns(SampleLand.SEA_X / 16, 2);
        assertEquals(SampleLand.FLUID_HEIGHT, sea.top(15, 0));
        assertEquals(SampleLand.OCEAN, sea.biome(15, 0));
        LandColumns edge = bent.columns(0, 2);
        assertEquals(LandPlan.IRIS, edge.owner(7, 0));
        assertThrows(IllegalStateException.class, () -> edge.ground(7, 0));
        assertEquals(79 + SampleLand.OFFSET + 5, edge.ground(8, 0));
        assertNull(bent.columns(9, 2));
    }

    @Test
    public void waterKeepsItsHeightWhenTheGroundMoves() {
        int x = SampleLand.POND_X % 16;
        int z = SampleLand.POND_Z % 16;
        int[][] shiftGroundTop = {{-4, 60, 67}, {2, 66, 67}, {5, 69, 69}};
        for (int[] expected : shiftGroundTop) {
            SampleLand bent = new SampleLand((blockX, blockZ) -> expected[0]);
            LandColumns pond = bent.columns(SampleLand.POND_X / 16, SampleLand.POND_Z / 16);
            assertEquals(expected[1], pond.ground(x, z));
            assertEquals(expected[2], pond.top(x, z));
            assertEquals(expected[2], pond.fluid(x, z));
            assertEquals(pond.ground(15, 15), pond.fluid(15, 15));
        }
    }

    @Test
    public void planAnswersAgreeWithEachOther() {
        LandPlan plan = sample.plan();
        Set<LandPlan.Reach> reaches = new HashSet<>();
        for (int chunkX = -12; chunkX <= 20; chunkX++) {
            for (int chunkZ = -12; chunkZ <= 20; chunkZ++) {
                int owned = 0;
                int near = 0;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        int blockX = chunkX * 16 + x;
                        int blockZ = chunkZ * 16 + z;
                        int owner = plan.owner(blockX, blockZ);
                        assertEquals(plan.owner(blockX & ~3, blockZ & ~3), owner);
                        assertEquals(owner != LandPlan.IRIS, plan.touches(blockX, blockZ, blockX, blockZ));
                        owned += owner == LandPlan.IRIS ? 0 : 1;
                        near += plan.distance(blockX, blockZ) == Integer.MAX_VALUE ? 0 : 1;
                    }
                }
                LandPlan.Reach reach = owned == 256 ? LandPlan.Reach.LAND : owned > 0 ? LandPlan.Reach.MIXED
                        : near > 0 ? LandPlan.Reach.BESIDE : LandPlan.Reach.IRIS;
                assertEquals(chunkX + ", " + chunkZ, reach, plan.reach(chunkX, chunkZ));
                reaches.add(reach);
            }
        }
        assertEquals(Set.of(LandPlan.Reach.values()), reaches);
        assertEquals(1, plan.distance(SampleLand.FIRST, 40));
        assertEquals(1, plan.distance(SampleLand.FIRST - 1, 40));
        assertEquals(0D, plan.waterWeight(SampleLand.FIRST - 1, 40), 0D);
        assertEquals(1D, plan.waterWeight(SampleLand.FIRST - 16, 40), 0D);
        assertEquals(1D, plan.waterWeight(-4000, 40), 0D);
    }

    @Test
    public void moverCarriesTheLandByItsOffset() {
        LandBlocks land = sample.chunk(sample.land(), SampleLand.POND_X / 16, SampleLand.POND_Z / 16);
        int[] tops = new int[256];
        List<String> updates = new ArrayList<>();
        LandMover.write(land, sample.land().source().states(), sample.plan()::shift, sample.land().offset(), new LandMover.Target() {
            @Override
            public void block(int x, int worldY, int z, int block) {
                assertEquals(land.block(x, worldY - SampleLand.OFFSET, z), block);
                tops[x * 16 + z] = Math.max(tops[x * 16 + z], worldY);
            }

            @Override
            public void update(int x, int worldY, int z) {
                updates.add(x + " " + worldY + " " + z);
            }
        });
        LandColumns columns = sample.columns(land.x(), land.z());
        for (int column = 0; column < tops.length; column++) {
            assertEquals(columns.top(column / 16, column % 16), tops[column]);
        }
        assertEquals(List.of("4 67 8"), updates);
    }

    @Test
    public void biomesOfALandHaveAStandIn() {
        IrisBiome plains = sample.biomes().of(sample.land(), SampleLand.PLAINS);
        assertEquals("minecraft:plains", plains.getLoadKey());
        assertEquals("minecraft:plains", plains.getDerivativeKey());
        assertSame(plains, sample.biomes().of(sample.land(), SampleLand.PLAINS));
        assertTrue(LandBiomes.isLand(plains));
        assertTrue(plains.isLand());
        assertTrue(sample.biomes().of(sample.land(), SampleLand.OCEAN).isSea());
        assertTrue(plains.getLayers().isEmpty() && plains.getGenerators().isEmpty());
        IrisBiome own = new IrisBiome();
        assertFalse(LandBiomes.isLand(own));
        own.setLoadKey("tropical/plains");
        assertFalse(LandBiomes.isLand(own));
    }

    @Test
    public void biomesCanBeNamedWithoutALand() {
        assertSame(LandBiomes.named("minecraft:plains"), LandBiomes.named("minecraft:plains"));
        assertTrue(LandBiomes.named("minecraft:plains").isLand());
        assertTrue(LandBiomes.named("minecraft:river").isSea());
        assertTrue(LandBiomes.named("minecraft:deep_ocean").isSea());
        assertTrue(LandBiomes.named("minecraft:beach").isShore());
        IrisBiome unknown = LandBiomes.named("terralith:alpine_grove");
        assertEquals("terralith:alpine_grove", unknown.getDerivativeKey());
        assertTrue(unknown.isLand());
        assertTrue(unknown.getColor(), unknown.getColor().matches("#[0-9a-f]{6}"));
    }
}
