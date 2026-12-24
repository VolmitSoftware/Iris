package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** The region a focus biome stands in. */
public final class FocusRegions {
    private FocusRegions() {
    }

    /**
     * The first region that lists the biome or places it along its rivers, else the first one with a biome that leads
     * to it, else null.
     *
     * @param biomes finds a biome by its key, or null for one that does not generate
     */
    public static IrisRegion find(IrisDimension dimension, String focus, Collection<IrisRegion> regions, Function<String, IrisBiome> biomes) {
        for (IrisRegion region : regions) {
            if (region.getNaturalBiomeIds().contains(focus) || ShoreBiomeLineages.placedIn(dimension, region, biomes).contains(focus)) {
                return region;
            }
        }
        for (IrisRegion region : regions) {
            if (leadsTo(dimension, focus, region, biomes)) {
                return region;
            }
        }
        return null;
    }

    private static boolean leadsTo(IrisDimension dimension, String focus, IrisRegion region, Function<String, IrisBiome> biomes) {
        Deque<String> pending = new ArrayDeque<>(region.getNaturalBiomeIds());
        pending.addAll(ShoreBiomeLineages.placedIn(dimension, region, biomes));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String key = pending.poll();
            IrisBiome biome = key.isBlank() || !seen.add(key) ? null : biomes.apply(key);
            if (biome == null) {
                continue;
            }
            if (key.equals(focus)) {
                return true;
            }
            pending.addAll(biome.getChildKeys());
            if (biome.getCarvingBiome() != null) {
                pending.add(biome.getCarvingBiome());
            }
        }
        return false;
    }

    /** A region for a biome that no region leads to. */
    public static IrisRegion around(IrisDimension dimension, String focus) {
        IrisRegion region = new IrisRegion();
        region.getLandBiomes().add(IrisBiomeEntry.plain(focus));
        region.getSeaBiomes().add(IrisBiomeEntry.plain(focus));
        region.getShoreBiomes().add(IrisBiomeEntry.plain(focus));
        region.setLoadKey("iris-focus/" + UUID.nameUUIDFromBytes((dimension.getLoadKey() + "\u0000" + focus).getBytes(StandardCharsets.UTF_8)));
        return region;
    }
}
