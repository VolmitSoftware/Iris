package art.arcane.iris.generation.runtime;

import java.util.concurrent.atomic.LongAdder;

public enum GenerationCounter {
    CORNER_STARCASTS("corner_starcasts"),
    PIECE_SIZE_HITS("piece_size_hits"),
    PIECE_SIZE_MISSES("piece_size_misses"),
    PIECE_SIZE_WAITS("piece_size_waits"),
    PIECE_SIZE_WAIT_NANOS("piece_size_wait_nanos"),
    BIOME_CACHE_HITS("biome_cache_hits"),
    BIOME_CACHE_MISSES("biome_cache_misses"),
    BIOME_CACHE_EVICTIONS("biome_cache_evictions"),
    SURFACE_CACHE_HITS("surface_cache_hits"),
    SURFACE_CACHE_MISSES("surface_cache_misses"),
    SURFACE_CACHE_EVICTIONS("surface_cache_evictions"),
    CAVE_LATTICE_READS("cave_lattice_reads"),
    CAVE_LATTICE_SAMPLES("cave_lattice_samples"),
    CAVE_WARP_SAMPLES("cave_warp_samples"),
    GPU_CAVE_BANDS_PLANNED("gpu_cave_bands_planned"),
    GPU_CAVE_BANDS_READY("gpu_cave_bands_ready"),
    GPU_CAVE_BANDS_OVERLAPPED("gpu_cave_bands_overlapped"),
    GPU_TUNNEL_REJECTIONS("gpu_tunnel_rejections"),
    GPU_TUNNEL_MASKS("gpu_tunnel_masks"),
    GPU_TUNNEL_BLOCKS("gpu_tunnel_blocks");

    public static final boolean ENABLED = Boolean.getBoolean("iris.generation.counters");

    private final String key;
    private final LongAdder count = new LongAdder();

    GenerationCounter(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public void add(long amount) {
        count.add(amount);
    }

    public void increment() {
        count.increment();
    }

    public long sum() {
        return count.sum();
    }
}
