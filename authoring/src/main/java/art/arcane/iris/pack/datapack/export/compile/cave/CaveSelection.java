package art.arcane.iris.pack.datapack.export.compile.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeCodes;
import art.arcane.iris.pack.datapack.export.compile.biome.CarvingBand;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The caves of a dimension: one layer for the cave biomes of the columns and one for each band of dimension carving. */
public record CaveSelection(List<CaveLayer> layers) {
    private static final int UNCOVERED = -1;
    private static final double HALF = 0.5;
    private static final Comparator<ClimateLayout.ClimateEntry> CODE_ORDER = Comparator
            .comparingDouble(ClimateLayout.ClimateEntry::min)
            .thenComparingDouble(ClimateLayout.ClimateEntry::max)
            .thenComparing(ClimateLayout.ClimateEntry::biomeId);

    public CaveSelection {
        layers = List.copyOf(layers);
    }

    public static CaveSelection resolve(CaveInputs inputs, IrisDimension dimension, IrisData data, BiomeCodes codes, List<CarvingBand> bands) {
        if (!carves(dimension)) {
            return new CaveSelection(List.of());
        }
        List<CaveLayer> layers = new ArrayList<>(bands.size() + 1);
        columns(inputs, dimension, data, codes).ifPresent(layers::add);
        for (CarvingBand band : bands) {
            band(inputs, data, band).ifPresent(layers::add);
        }
        return new CaveSelection(layers);
    }

    private static Optional<CaveLayer> columns(CaveInputs inputs, IrisDimension dimension, IrisData data, BiomeCodes codes) {
        Cases cases = new Cases();
        IrisCaveProfile dimensionProfile = dimension.getCaveProfile();
        int fallback = enabled(dimensionProfile) ? cases.of(source(inputs, inputs.resource(), dimensionProfile)) : UNCOVERED;
        List<Double> thresholds = new ArrayList<>();
        List<Integer> leaves = new ArrayList<>();
        leaves.add(fallback);
        List<ClimateLayout.ClimateEntry> entries = caveEntries(codes, regionCaveBiomes(dimension, data));
        for (int position = 0; position < entries.size(); position++) {
            ClimateLayout.ClimateEntry entry = entries.get(position);
            Optional<CaveSource> source = entrySource(inputs, dimension, data, codes.loadKeyByBiomeId().get(entry.biomeId()));
            int selected = source.map(cases::of).orElse(fallback);
            append(thresholds, leaves, entry.min(), selected);
            double nextMin = position + 1 < entries.size() ? entries.get(position + 1).min() : Double.POSITIVE_INFINITY;
            if (entry.max() < nextMin) {
                append(thresholds, leaves, entry.max(), fallback);
            }
        }
        return cases.index(codes.caveCode(), thresholds, leaves).map(index -> new CaveLayer(index, cases.sources, inputs.minY(), inputs.maxY(), 0));
    }

    private static Optional<CaveLayer> band(CaveInputs inputs, IrisData data, CarvingBand band) {
        int top = band.maxY() + band.roll();
        Cases cases = new Cases();
        List<Double> thresholds = new ArrayList<>();
        List<Integer> leaves = new ArrayList<>();
        for (int position = 0; position < band.biomes().size(); position++) {
            IrisBiome biome = data.getBiomeLoader().load(band.biomes().get(position), false);
            int selected = biome == null || !enabled(biome.getCaveProfile())
                    ? UNCOVERED
                    : cases.of(new CaveSource("biomes/" + biome.getLoadKey(), biome.getCaveProfile(), band.minY(), top));
            if (leaves.isEmpty()) {
                leaves.add(selected);
            } else {
                append(thresholds, leaves, position - HALF, selected);
            }
        }
        return cases.index(band.index(), thresholds, leaves).map(index -> new CaveLayer(index, cases.sources, band.minY(), top, band.roll()));
    }

    static boolean carves(IrisDimension dimension) {
        return dimension.isCarvingEnabled() && !dimension.getDisabledComponents().contains(ReservedFlag.CARVED);
    }

    public List<CaveSource> sources() {
        return layers.stream().map(CaveLayer::profiles).flatMap(List::stream).toList();
    }

    private static void append(List<Double> thresholds, List<Integer> leaves, double start, int selected) {
        if (leaves.getLast() == selected) {
            return;
        }
        thresholds.add(start);
        leaves.add(selected);
    }

    private static List<ClimateLayout.ClimateEntry> caveEntries(BiomeCodes codes, Set<String> caveBiomes) {
        List<ClimateLayout.ClimateEntry> entries = new ArrayList<>();
        for (ClimateLayout.ClimateEntry entry : codes.layout().entries()) {
            if (entry.axis() == ClimateLayout.ClimateAxis.DEPTH && caveBiomes.contains(codes.loadKeyByBiomeId().get(entry.biomeId()))) {
                entries.add(entry);
            }
        }
        entries.sort(CODE_ORDER);
        return entries;
    }

    private static Set<String> regionCaveBiomes(IrisDimension dimension, IrisData data) {
        Set<String> caveBiomes = new HashSet<>();
        for (String regionKey : dimension.getRegionKeys()) {
            IrisRegion region = regionKey == null ? null : data.getRegionLoader().load(regionKey, false);
            if (region != null && !region.isCompatExcluded()) {
                caveBiomes.addAll(region.getCaveBiomeFamily(data));
            }
        }
        return caveBiomes;
    }

    private static Optional<CaveSource> entrySource(CaveInputs inputs, IrisDimension dimension, IrisData data, String loadKey) {
        IrisBiome biome = loadKey == null ? null : data.getBiomeLoader().load(loadKey, false);
        if (biome == null || biome.isCompatExcluded()) {
            return Optional.empty();
        }
        if (enabled(biome.getCaveProfile())) {
            return Optional.of(source(inputs, "biomes/" + biome.getLoadKey(), biome.getCaveProfile()));
        }
        for (String regionKey : dimension.getRegionKeys()) {
            IrisRegion region = regionKey == null ? null : data.getRegionLoader().load(regionKey, false);
            if (region == null || region.isCompatExcluded() || !region.getCaveBiomeFamily(data).contains(loadKey) || !enabled(region.getCaveProfile())) {
                continue;
            }
            return Optional.of(source(inputs, "regions/" + region.getLoadKey(), region.getCaveProfile()));
        }
        return Optional.empty();
    }

    private static CaveSource source(CaveInputs inputs, String resource, IrisCaveProfile profile) {
        return new CaveSource(resource, profile, inputs.minY(), inputs.maxY());
    }

    private static boolean enabled(IrisCaveProfile profile) {
        return profile != null && profile.isEnabled();
    }

    private static final class Cases {
        private final Map<IrisCaveProfile, Integer> positions = new LinkedHashMap<>();
        private final List<CaveSource> sources = new ArrayList<>();

        private int of(CaveSource source) {
            Integer existing = positions.putIfAbsent(source.profile(), sources.size());
            if (existing != null) {
                return existing;
            }
            sources.add(source);
            return sources.size() - 1;
        }

        private Optional<Field> index(Field input, List<Double> thresholds, List<Integer> leaves) {
            if (sources.isEmpty()) {
                return Optional.empty();
            }
            List<Field> constants = new ArrayList<>(leaves.size());
            for (int leaf : leaves) {
                constants.add(new Field.Const(leaf == UNCOVERED ? sources.size() : leaf));
            }
            return Optional.of(thresholds.isEmpty() ? constants.getFirst() : new Field.Partition(input, thresholds, constants));
        }
    }
}
