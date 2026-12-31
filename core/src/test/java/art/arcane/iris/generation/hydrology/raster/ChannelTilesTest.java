package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class ChannelTilesTest {
    @Test
    public void overlappingSurveysShareLevelsOnlyForTheSameCourseAndSegments() {
        ChannelTiles tiles = new ChannelTiles();
        Reach reach = StillReach.of(1);
        AtomicInteger samples = new AtomicInteger();
        WaterLevels.Water water = (x, z, column) -> {
            samples.incrementAndGet();
            if (x == -2) {
                column.dry(z == -3);
            } else {
                column.flowing(x + 16 * z, WaterRole.CHANNEL, reach);
            }
        };
        ChannelTiles.Tile first = tiles.tile(-4, -4, reach, 0, 1, water);
        WaterLevels.Column column = new WaterLevels.Column();
        for (int z = -4; z < 0; z++) {
            for (int x = -4; x < 0; x++) {
                assertSame(first, tiles.tile(x, z, reach, 0, 1, water));
                column.dry(false);
                assertTrue(first.read(x, z, column));
                assertEquals(x == -2 ? WaterLevels.DRY : x + 16 * z, column.level());
                assertEquals(x == -2 && z == -3, column.rock());
                assertSame(x == -2 ? null : reach, column.reach());
            }
        }
        assertEquals(16, samples.get());
        assertNotSame(first, tiles.tile(-4, -4, StillReach.of(1), 0, 1, water));
        assertNotSame(first, tiles.tile(-4, -4, reach, 1, 1, water));
        assertNotSame(first, tiles.tile(-4, -4, reach, 0, 2, water));
        assertNotSame(first, tiles.tile(0, 0, reach, 0, 1, water));
    }

    @Test
    public void confluencesAndAdjustedCoursesKeepTheirLocalSearch() {
        Reach one = StillReach.of(1);
        Reach two = StillReach.of(2);
        IdentityHashMap<Reach, Reach> plans = new IdentityHashMap<>();
        plans.put(one, one);
        plans.put(two, two);
        ReachGeometry.Lookup lookup = new ReachGeometry.Lookup(123L, 64, plans);
        ReachSegments segments = new ReachSegments(2, true);
        segments.coverChannels(-4, -4, 3, 3);
        segments.addAll(one);
        ChannelTiles tiles = new ChannelTiles();
        WaterLevels.Column column = new WaterLevels.Column();
        WaterLevels.Water river = (x, z, out) -> out.flowing(80, WaterRole.CHANNEL, one);
        segments.prepareChannels();
        segments.shareChannels(tiles, lookup, river);
        assertTrue(segments.readChannel(0, 0, column));
        assertEquals(80, column.level());
        plans.put(one, StillReach.of(1));
        segments.shareChannels(tiles, lookup, river);
        assertFalse(segments.readChannel(0, 0, column));
        plans.put(one, one);
        segments.addAll(two);
        segments.prepareChannels();
        segments.shareChannels(tiles, lookup, river);
        assertFalse(segments.readChannel(0, 0, column));
    }
}
