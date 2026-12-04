package art.arcane.iris.generation.hydrology.grid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The anchors a planner located on its site lattice, remembered least recently used first out. Locating runs outside
 * the lock, so two threads may locate one site at once; both results are equal and the last one stays.
 */
public final class SiteMemo<A> {
    private final Map<Long, A> sites;
    private final SiteLocator<A> locator;

    public SiteMemo(int capacity, SiteLocator<A> locator) {
        this.locator = locator;
        this.sites = new LinkedHashMap<>(capacity, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, A> eldest) {
                return size() > capacity;
            }
        };
    }

    public A at(int siteX, int siteZ) {
        long key = ((long) siteX << 32) | (siteZ & 0xFFFFFFFFL);
        synchronized (sites) {
            A known = sites.get(key);
            if (known != null) {
                return known;
            }
        }
        A anchor = locator.locate(siteX, siteZ);
        synchronized (sites) {
            sites.put(key, anchor);
        }
        return anchor;
    }

    /**
     * The anchors {@code keep} accepts among the sites of a lattice of {@code spacing} blocks that lie within
     * {@code reach} blocks of (x, z), row by row.
     */
    public List<A> around(double x, double z, double reach, int spacing, Predicate<A> keep) {
        int minSiteX = Math.floorDiv((int) Math.floor(x - reach), spacing);
        int maxSiteX = Math.floorDiv((int) Math.ceil(x + reach), spacing);
        int minSiteZ = Math.floorDiv((int) Math.floor(z - reach), spacing);
        int maxSiteZ = Math.floorDiv((int) Math.ceil(z + reach), spacing);
        List<A> found = new ArrayList<>();
        for (int siteZ = minSiteZ; siteZ <= maxSiteZ; siteZ++) {
            for (int siteX = minSiteX; siteX <= maxSiteX; siteX++) {
                A anchor = at(siteX, siteZ);
                if (keep.test(anchor)) {
                    found.add(anchor);
                }
            }
        }
        return found;
    }

    @FunctionalInterface
    public interface SiteLocator<A> {
        A locate(int siteX, int siteZ);
    }
}
