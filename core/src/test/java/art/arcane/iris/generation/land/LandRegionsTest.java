package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class LandRegionsTest {
    private static final int REGIONS = 300;

    /** The first half of the way changes its region with every cell, the second only every 64 blocks. */
    @Test
    public void hundredsOfRegionsKeepTheirNumbers() {
        List<IrisRegion> withLand = IntStream.range(0, REGIONS).mapToObj(LandRegionsTest::region).toList();
        ProceduralStream<IrisRegion> picked = ProceduralStream.of((x, z) -> withLand.get(number((int) Math.floor(x))),
                Interpolated.of(region -> 0D, value -> withLand.getFirst()));
        try (LandRegions regions = new LandRegions(new LandRegions.Options(null, null, null, picked, withLand, LandRegions.BareRegion.create(),
                new MemoryBudget(() -> Long.MAX_VALUE)))) {
            for (int blockX = 0; blockX < REGIONS * (LandRegions.CELL + LandRegions.TILE); blockX += LandRegions.CELL) {
                assertEquals("block " + blockX, number(blockX), regions.number(blockX, 0));
                assertSame("block " + blockX, withLand.get(number(blockX)), regions.at(blockX, 0));
            }
        }
    }

    private static int number(int blockX) {
        int cells = REGIONS * LandRegions.CELL;
        return blockX < cells ? blockX / LandRegions.CELL : Math.min(blockX / LandRegions.TILE, REGIONS - 1);
    }

    private static IrisRegion region(int number) {
        IrisRegion region = new IrisRegion();
        region.setLoadKey("region" + number);
        return region.setLand(new IrisRegionLand().setDimension("sample:land"));
    }
}
