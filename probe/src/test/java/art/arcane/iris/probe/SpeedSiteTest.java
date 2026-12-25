package art.arcane.iris.probe;

import art.arcane.iris.generation.runtime.GenerationMeter.Chunk;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SpeedSiteTest {
    @Test
    public void theSitesAreTheSameEveryTimeAndFarApart() {
        List<SpeedSite> sites = SpeedSite.spread(8, 8, 96);

        assertEquals(sites, SpeedSite.spread(8, 8, 96));
        assertEquals(8, sites.size());
        for (SpeedSite site : sites) {
            for (SpeedSite other : sites) {
                double distance = Math.hypot(site.chunkX() - other.chunkX(), site.chunkZ() - other.chunkZ());
                assertTrue(site + " and " + other + " are " + distance + " apart", site.equals(other) || distance >= 72.0);
            }
        }
    }

    @Test
    public void theRingsOfASiteCoverTheLandAroundItOnce() {
        SpeedSite site = new SpeedSite(-3, 5, 4);
        Set<Chunk> covered = new HashSet<>();

        assertEquals(16, site.chunks(0).size());
        for (int distance = 0; distance <= 3; distance++) {
            for (Chunk chunk : site.chunks(distance)) {
                assertTrue(covered.add(chunk));
            }
        }

        assertEquals(100, covered.size());
        assertTrue(covered.contains(new Chunk(-6, 2)));
        assertTrue(covered.contains(new Chunk(3, 11)));
    }

    @Test
    public void anAreaTouchesASiteWhenTheyShareAChunk() {
        SpeedSite site = new SpeedSite(10, 20, 2);

        assertTrue(site.touches(0, 0, 10, 20));
        assertTrue(site.touches(11, 21, 30, 30));
        assertFalse(site.touches(12, 20, 30, 30));
        assertFalse(site.touches(0, 0, 11, 19));
    }
}
