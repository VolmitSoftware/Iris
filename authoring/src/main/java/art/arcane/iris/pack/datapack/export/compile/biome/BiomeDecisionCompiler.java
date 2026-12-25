package art.arcane.iris.pack.datapack.export.compile.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.noise.StyleCompiler;
import art.arcane.iris.pack.datapack.export.ir.Axis;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.DimensionDef;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.loading.IrisData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

public final class BiomeDecisionCompiler {
    private static final long REGION_SALT = 883L;
    private static final long CONTINENT_SALT = 234_234_565L;
    private static final long PICK_SALT = 1_000L;
    private static final long CHILD_SALT = 123L;
    private static final long SHORE_SALT = 3_458_612L;
    private static final double SURFACE_SPAN = 1.0;
    private static final double UNDERGROUND_MIN = 1.25;
    private static final double UNDERGROUND_MAX = 2.0;
    private static final double MINIMUM_CAVE_DEPTH = 8.0;
    private static final double NO_CAVE_DEPTH = 100_000.0;
    private static final int DEEP_FLOOR_Y = -8;
    private static final int DEEP_ABOVE_MIN_Y = 40;

    private final StyleCompiler styles;

    public BiomeDecisionCompiler(StyleCompiler styles) {
        this.styles = Objects.requireNonNull(styles);
    }

    public BiomeDecision compile(PackCompileContext context) {
        IrisDimension dimension = context.dimension();
        IrisData data = context.data();
        DimensionDef dimensionDef = context.dimensionDef();
        BiomePools pools = BiomePools.load(dimension, data);
        CarvingZones carving = CarvingZones.plan(dimension, data, Math.max(DEEP_FLOOR_Y, dimensionDef.minY() + DEEP_ABOVE_MIN_Y));
        List<String> surfaceKeys = List.copyOf(pools.surface());
        SortedSet<String> undergroundSet = new TreeSet<>(pools.cave());
        undergroundSet.addAll(carving.biomes(data));
        List<String> undergroundKeys = List.copyOf(undergroundSet);
        Map<String, Integer> surfaceIndex = indexOf(surfaceKeys);
        Map<String, Integer> undergroundIndex = indexOf(undergroundKeys);
        Map<String, String> ids = biomeIds(context.namespace(), surfaceKeys, undergroundKeys);
        double[] surfaceCodes = codes(-SURFACE_SPAN, SURFACE_SPAN, surfaceKeys.size());
        double[] undergroundCodes = codes(UNDERGROUND_MIN, UNDERGROUND_MAX, undergroundKeys.size());
        Build build = new Build(pools, surfaceKeys, surfaceIndex,
                new SelectorCompiler(styles.selectors(), new SelectorCompiler.Sources(data, context.noises(), context.capabilities())));
        IndexedField region = build.region(dimension);
        IndexedField bridge = build.selectors.scaled(dimension.getContinentalStyle(), 1.0 / dimension.getContinentZoom(), CONTINENT_SALT)
                .partition(List.of(dimension.getLandChance()), List.of(BiomeDecision.LAND, BiomeDecision.SEA))
                .shared("biome/bridge");
        RegionPicks picks = build.regionPicks(dimension, bridge, undergroundIndex, context.diagnostics());
        BiomeSlots surfaceSlots = new BiomeSlots(surfaceKeys, surfaceIndex, 0);
        List<IndexedField> chains = List.of(
                build.implode("biome/land", IndexedField.select(region, picks.land()).shared("biome/land/pick"), surfaceSlots),
                build.implode("biome/sea", IndexedField.select(region, picks.sea()).shared("biome/sea/pick"), surfaceSlots),
                build.implode("biome/shore", IndexedField.select(region, picks.shore()).shared("biome/shore/pick"), surfaceSlots));
        IndexedField baseSurface = IndexedField.select(bridge, chains.subList(0, 2));
        List<Integer> wetlandFloors = build.wetlandFloors(baseSurface);
        IndexedField wetland = build.wetland(IndexedField.select(region, picks.landBase()), baseSurface, wetlandFloors);
        IndexedField caveSlot = build.implode("biome/cave", IndexedField.select(region, picks.caves()).shared("biome/cave"),
                new BiomeSlots(undergroundKeys, undergroundIndex, BiomeDecision.SURFACE_SLOT + 1));
        Field caveCode = caveSlot.lookup(value -> value == BiomeDecision.SURFACE_SLOT ? 0.0 : undergroundCodes[value - 1]);
        Field requiredDepth = caveSlot.lookup(value -> value == BiomeDecision.SURFACE_SLOT
                ? NO_CAVE_DEPTH
                : Math.max(MINIMUM_CAVE_DEPTH, pools.biome(undergroundKeys.get(value - 1)).getCaveMinDepthBelowSurface()));
        Field y = blockY(dimensionDef);
        List<IndexedField> carvingSlots = carving.slots(build.selectors, data, key -> undergroundIndex.get(key) + 1);
        BiomeCodes base = new BiomeCodes(
                new Field.Shared(BiomeCodes.BASE_CODE, baseSurface.lookup(index -> surfaceCodes[index])),
                caveCode,
                new Field.Const(0.0),
                layout(ids, surfaceKeys, surfaceCodes, undergroundKeys, undergroundCodes),
                loadKeys(ids));
        BiomeDecision.Parts parts = new BiomeDecision.Parts(
                dimensionDef.fluidHeight(),
                bridge,
                wetland,
                wetlandFloors,
                shoreHeight(region, picks.shoreHeights()),
                chains,
                surfaceCodes,
                y,
                carving.zoneKeys(y),
                caveSlot,
                requiredDepth,
                carvingSlots,
                undergroundCodes);
        return new BiomeDecision(base, parts, carving.bands(build.selectors, data, dimensionDef.minY(), dimensionDef.minY() + dimensionDef.height() - 1));
    }

    private static Field shoreHeight(IndexedField region, List<Field> heights) {
        if (region.isConstant()) {
            return heights.get(region.values().getFirst());
        }
        if (new HashSet<>(heights).size() == 1) {
            return heights.getFirst();
        }
        return new Field.Shared("biome/shore_height", new Field.Mux(region.field(), heights));
    }

    private static SortedMap<String, String> loadKeys(Map<String, String> ids) {
        SortedMap<String, String> loadKeys = new TreeMap<>();
        for (Map.Entry<String, String> entry : ids.entrySet()) {
            loadKeys.put(entry.getValue(), entry.getKey());
        }
        return loadKeys;
    }

    private static Map<String, Integer> indexOf(List<String> keys) {
        Map<String, Integer> index = new HashMap<>(keys.size() * 2);
        for (int position = 0; position < keys.size(); position++) {
            index.put(keys.get(position), position);
        }
        return index;
    }

    private static Map<String, String> biomeIds(String namespace, List<String> surfaceKeys, List<String> undergroundKeys) {
        SortedSet<String> all = new TreeSet<>(surfaceKeys);
        all.addAll(undergroundKeys);
        Set<String> taken = new HashSet<>();
        Map<String, String> ids = new TreeMap<>();
        for (String key : all) {
            ids.put(key, BiomeIdSanitizer.sanitize(namespace, key, taken));
        }
        return ids;
    }

    private static double[] codes(double min, double max, int count) {
        double[] codes = new double[count];
        double half = (max - min) / (2.0 * Math.max(1, count));
        for (int index = 0; index < count; index++) {
            codes[index] = min + (2 * index + 1) * half;
        }
        return codes;
    }

    private static ClimateLayout layout(Map<String, String> ids, List<String> surfaceKeys, double[] surfaceCodes, List<String> undergroundKeys, double[] undergroundCodes) {
        List<ClimateLayout.ClimateEntry> entries = new ArrayList<>(surfaceKeys.size() + undergroundKeys.size());
        double surfaceHalf = SURFACE_SPAN / Math.max(1, surfaceKeys.size());
        for (int index = 0; index < surfaceKeys.size(); index++) {
            entries.add(new ClimateLayout.ClimateEntry(ids.get(surfaceKeys.get(index)), ClimateLayout.ClimateAxis.TEMPERATURE,
                    surfaceCodes[index] - surfaceHalf, surfaceCodes[index] + surfaceHalf));
        }
        double undergroundHalf = (UNDERGROUND_MAX - UNDERGROUND_MIN) / (2.0 * Math.max(1, undergroundKeys.size()));
        for (int index = 0; index < undergroundKeys.size(); index++) {
            entries.add(new ClimateLayout.ClimateEntry(ids.get(undergroundKeys.get(index)), ClimateLayout.ClimateAxis.DEPTH,
                    undergroundCodes[index] - undergroundHalf, Math.min(UNDERGROUND_MAX, undergroundCodes[index] + undergroundHalf)));
        }
        return new ClimateLayout(entries);
    }

    private static Field blockY(DimensionDef dimension) {
        double bottom = dimension.minY();
        double top = dimension.minY() + dimension.height();
        return new Field.Coord(Axis.Y, Field.Tiling.CLAMP, bottom, top, bottom, top);
    }

    private static final class Build {
        private final BiomePools pools;
        private final List<String> surfaceKeys;
        private final Map<String, Integer> surfaceIndex;
        private final SelectorCompiler selectors;

        private Build(BiomePools pools, List<String> surfaceKeys, Map<String, Integer> surfaceIndex, SelectorCompiler selectors) {
            this.pools = pools;
            this.surfaceKeys = surfaceKeys;
            this.surfaceIndex = surfaceIndex;
            this.selectors = selectors;
        }

        private IndexedField region(IrisDimension dimension) {
            List<Integer> leaves = new ArrayList<>(pools.regions().size());
            for (int index = 0; index < pools.regions().size(); index++) {
                leaves.add(index);
            }
            if (leaves.size() == 1) {
                return IndexedField.constant(0);
            }
            return selectors.zoomed(dimension.getRegionStyle(), dimension.getRegionZoom(), REGION_SALT)
                    .partition(pools.regionCuts, leaves, dimension.hasWeightedRegions())
                    .shared("biome/region");
        }

        private RegionPicks regionPicks(IrisDimension dimension, IndexedField bridge, Map<String, Integer> undergroundIndex, List<ExportDiagnostic> diagnostics) {
            int count = pools.regions().size();
            RegionPicks picks = new RegionPicks(new ArrayList<>(count), new ArrayList<>(count), new ArrayList<>(count), new ArrayList<>(count), new ArrayList<>(count),
                    new ArrayList<>(count));
            for (int position = 0; position < count; position++) {
                BiomePools.RegionPools regionPools = pools.regions().get(position);
                IrisRegion region = regionPools.region();
                IndexedField landPick = pick(dimension, regionPools, InferredType.LAND, surfaceIndex::get, 0);
                IndexedField seaPick = pick(dimension, regionPools, InferredType.SEA, surfaceIndex::get, 0);
                IndexedField land = landPick == null ? seaPick : landPick;
                IndexedField sea = seaPick == null ? landPick : seaPick;
                IndexedField shore = pick(dimension, regionPools, InferredType.SHORE, surfaceIndex::get, 0);
                IndexedField cave = pick(dimension, regionPools, InferredType.CAVE, undergroundIndex::get, 1);
                picks.land().add(land);
                picks.sea().add(sea);
                picks.shore().add(shore == null ? IndexedField.select(bridge, List.of(land, sea)) : shore);
                picks.caves().add(cave == null ? IndexedField.constant(BiomeDecision.SURFACE_SLOT) : cave);
                picks.shoreHeights().add(shoreHeight(region, position));
                // Runtime picks a sea-continent base from the land list when the region has no sea biomes.
                picks.landBase().add(IndexedField.select(bridge, List.of(
                        IndexedField.constant(landPick == null ? 0 : 1),
                        IndexedField.constant(landPick != null && seaPick == null ? 1 : 0))));
                if (region.getShoreMinimumWidth() > 0.0) {
                    diagnostics.add(new ExportDiagnostic(ExportLimit.SHORE_WIDTH, "regions/" + region.getLoadKey(),
                            "Shore widening by slope is not exported; the shore band follows the shore height only"));
                }
            }
            return picks;
        }

        private IndexedField pick(IrisDimension dimension, BiomePools.RegionPools regionPools, InferredType type, Function<String, Integer> index, int offset) {
            List<IrisBiome> pool = regionPools.of(type);
            if (pool.isEmpty()) {
                return null;
            }
            List<Integer> leaves = new ArrayList<>(pool.size());
            for (IrisBiome biome : pool) {
                leaves.add(index.apply(biome.getLoadKey()) + offset);
            }
            if (pool.size() == 1) {
                return IndexedField.constant(leaves.getFirst());
            }
            IrisRegion region = regionPools.region();
            double zoom = switch (type) {
                case LAND -> dimension.getBiomeZoom() * dimension.getLandZoom() * region.getLandBiomeZoom();
                case SEA -> dimension.getBiomeZoom() * dimension.getSeaZoom() * region.getSeaBiomeZoom();
                case SHORE -> dimension.getBiomeZoom() * region.getShoreBiomeZoom();
                case CAVE -> dimension.getBiomeZoom() * region.getCaveBiomeZoom();
            };
            IrisGeneratorStyle style = switch (type) {
                case LAND -> dimension.getLandBiomeStyle();
                case SEA -> dimension.getSeaBiomeStyle();
                case SHORE -> dimension.getShoreBiomeStyle();
                case CAVE -> dimension.getCaveBiomeStyle();
            };
            return selectors.zoomed(style, zoom, PICK_SALT + type.ordinal()).biomePartition(regionPools.cuts().get(type), leaves);
        }

        private Field shoreHeight(IrisRegion region, int position) {
            if (region.getShoreHeightMin() == region.getShoreHeightMax()) {
                return new Field.Const(region.getShoreHeightMin());
            }
            return selectors.sampled(NoiseStyle.IRIS.style(), region.getShoreHeightZoom(), SHORE_SALT + position, region::getShoreHeight).curve();
        }

        // A child inherits its root's list, and the imploded biome's own floor decides, so the floor reads the base chain end.
        private List<Integer> wetlandFloors(IndexedField baseSurface) {
            SortedSet<Integer> floors = new TreeSet<>();
            for (int index : baseSurface.values()) {
                int floor = floor(index);
                if (floor < 0) {
                    floors.add(floor);
                }
            }
            return List.copyOf(floors);
        }

        private IndexedField wetland(IndexedField landBase, IndexedField baseSurface, List<Integer> floors) {
            if (floors.isEmpty()) {
                return IndexedField.constant(0);
            }
            IndexedField floorClass = baseSurface.remap(index -> floor(index) < 0 ? floors.indexOf(floor(index)) + 1 : 0);
            return IndexedField.select(landBase, List.of(IndexedField.constant(0), floorClass));
        }

        private int floor(int surfaceIndex) {
            return pools.biome(surfaceKeys.get(surfaceIndex)).getSurfaceFloorOffset();
        }

        private IndexedField implode(String name, IndexedField start, BiomeSlots slots) {
            IndexedField current = start;
            for (int hop = 0; hop < BiomePools.MAX_CHILD_HOPS; hop++) {
                List<Integer> movers = new ArrayList<>();
                for (int value : current.values()) {
                    BiomePools.ChildPlan plan = slots.holdsBiome(value) ? pools.plan(slots.biome(value)) : null;
                    if (plan != null && plan.moves()) {
                        movers.add(value);
                    }
                }
                if (movers.isEmpty()) {
                    return current;
                }
                Map<Integer, IndexedField> moved = new HashMap<>(movers.size() * 2);
                for (int mover : movers) {
                    moved.put(mover, slots.hops().computeIfAbsent(slots.biome(mover), parent -> hop(parent, slots)));
                }
                current = IndexedField.advance(current, moved).shared(name + "/hop" + (hop + 1));
            }
            return current;
        }

        private IndexedField hop(String parent, BiomeSlots slots) {
            IrisBiome biome = pools.biome(parent);
            BiomePools.ChildPlan plan = pools.plan(parent);
            List<Integer> leaves = new ArrayList<>(plan.choiceByIndex().size());
            for (String choice : plan.choiceByIndex()) {
                leaves.add(slots.slot(choice));
            }
            return selectors.scaled(biome.getChildStyle(), biome.getChildShrinkFactor(), CHILD_SALT)
                    .partition(plan.cuts(), leaves);
        }
    }

    /** Where each biome of one key list sits in an indexed field. Slots before {@code first} hold no biome. */
    private record BiomeSlots(List<String> keys, Map<String, Integer> index, int first, Map<String, IndexedField> hops) {
        BiomeSlots(List<String> keys, Map<String, Integer> index, int first) {
            this(keys, index, first, new HashMap<>());
        }

        boolean holdsBiome(int slot) {
            return slot >= first;
        }

        String biome(int slot) {
            return keys.get(slot - first);
        }

        int slot(String key) {
            return index.get(key) + first;
        }
    }

    private record RegionPicks(List<IndexedField> land, List<IndexedField> sea, List<IndexedField> shore, List<IndexedField> caves, List<Field> shoreHeights,
                               List<IndexedField> landBase) {
    }
}
