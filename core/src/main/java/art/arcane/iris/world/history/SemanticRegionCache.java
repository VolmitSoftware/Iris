package art.arcane.iris.world.history;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Least recently used caches of decoded region shards and of region summaries, keyed by packed region. */
final class SemanticRegionCache {
    private static final int MAXIMUM_CACHED_REGIONS = 64;
    private static final int MAXIMUM_CACHED_SUMMARIES = 256;
    private static final float LOAD_FACTOR = 0.75F;

    private final LinkedHashMap<Long, SemanticRegionShard> regions =
            new LinkedHashMap<>(MAXIMUM_CACHED_REGIONS, LOAD_FACTOR, true);
    private final LinkedHashMap<Long, SemanticRegionSummary> summaries =
            new LinkedHashMap<>(MAXIMUM_CACHED_SUMMARIES, LOAD_FACTOR, true);

    SemanticRegionShard region(long regionKey) {
        return regions.get(regionKey);
    }

    SemanticRegionSummary summary(long regionKey) {
        return summaries.get(regionKey);
    }

    /** Caches the region and keeps the summary cache in step with whatever summary the region already holds. */
    void putRegion(long regionKey, SemanticRegionShard region) {
        regions.put(regionKey, region);
        SemanticRegionSummary summary = region.cachedSummary();
        if (summary == null) {
            summaries.remove(regionKey);
        } else {
            putSummary(regionKey, summary);
        }
        evictEldest(regions, MAXIMUM_CACHED_REGIONS);
    }

    void putSummary(long regionKey, SemanticRegionSummary summary) {
        summaries.put(regionKey, summary);
        evictEldest(summaries, MAXIMUM_CACHED_SUMMARIES);
    }

    int regionCount() {
        return regions.size();
    }

    int summaryCount() {
        return summaries.size();
    }

    private static void evictEldest(LinkedHashMap<Long, ?> cache, int maximumEntries) {
        while (cache.size() > maximumEntries) {
            Iterator<? extends Map.Entry<Long, ?>> entries = cache.entrySet().iterator();
            entries.next();
            entries.remove();
        }
    }
}
