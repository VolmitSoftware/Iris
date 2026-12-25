package art.arcane.iris.pack.datapack.export.compile.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.pack.value.IrisRaritySelection;
import art.arcane.volmlib.util.math.Rarity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

final class CarvingZones {
    static final int SHALLOW_ZONE = 0;
    static final int CAVE_ZONE = 1;
    static final int FIRST_CARVING_ZONE = 2;
    private static final int MAX_CHILD_DEPTH = 32;
    private static final double MINIMUM_CHILD_SHRINK_FACTOR = 0.0001;
    private static final long CARVING_SALT = 0x0CA4_7E00L;

    private static final int MAX_ROLL = 128;

    private final IrisDimension dimension;
    private final int deepTop;
    private final List<Integer> cuts;
    private final List<Integer> zoneByInterval;
    private final List<Machine> machines;

    private CarvingZones(IrisDimension dimension, int deepTop, List<Integer> cuts, List<Integer> zoneByInterval, List<Machine> machines) {
        this.dimension = dimension;
        this.deepTop = deepTop;
        this.cuts = cuts;
        this.zoneByInterval = zoneByInterval;
        this.machines = machines;
    }

    static CarvingZones plan(IrisDimension dimension, IrisData data, int deepTop) {
        List<IrisDimensionCarvingEntry> entries = new ArrayList<>();
        if (dimension.getCarving() != null) {
            for (IrisDimensionCarvingEntry entry : dimension.getCarving()) {
                if (entry != null && entry.isEnabled() && entry.getRealBiome(data) != null) {
                    entries.add(entry);
                }
            }
        }
        SortedSet<Integer> cutSet = new TreeSet<>();
        cutSet.add(deepTop + 1);
        for (IrisDimensionCarvingEntry entry : entries) {
            IrisRange range = entry.getWorldYRange();
            if (range != null && range.getMin() <= range.getMax()) {
                cutSet.add((int) Math.ceil(range.getMin()));
                cutSet.add((int) Math.floor(range.getMax()) + 1);
            }
        }
        List<Integer> cuts = List.copyOf(cutSet);
        Map<String, IrisDimensionCarvingEntry> byId = dimension.getCarvingEntryIndex();
        Map<ZoneKey, Integer> zones = new LinkedHashMap<>();
        List<Machine> machines = new ArrayList<>();
        List<Integer> zoneByInterval = new ArrayList<>(cuts.size() + 1);
        for (int interval = 0; interval <= cuts.size(); interval++) {
            int y = interval == 0 ? cuts.getFirst() - 1 : cuts.get(interval - 1);
            IrisDimensionCarvingEntry root = null;
            List<Integer> inRange = new ArrayList<>();
            for (int position = 0; position < entries.size(); position++) {
                IrisDimensionCarvingEntry entry = entries.get(position);
                if (contains(entry, y)) {
                    root = entry;
                    inRange.add(position);
                }
            }
            if (root == null) {
                zoneByInterval.add(CAVE_ZONE);
                continue;
            }
            ZoneKey key = new ZoneKey(entries.indexOf(root), List.copyOf(inRange));
            Integer zone = zones.get(key);
            if (zone == null) {
                zone = FIRST_CARVING_ZONE + machines.size();
                zones.put(key, zone);
                machines.add(Machine.build(root, y, byId, data));
            }
            zoneByInterval.add(zone);
        }
        return new CarvingZones(dimension, deepTop, cuts, List.copyOf(zoneByInterval), List.copyOf(machines));
    }

    SortedSet<String> biomes(IrisData data) {
        SortedSet<String> biomes = new TreeSet<>();
        for (Machine machine : deepMachines()) {
            for (State state : machine.states()) {
                biomes.add(state.biome(data));
            }
        }
        return biomes;
    }

    IndexedField zoneKeys(Field y) {
        List<Double> thresholds = new ArrayList<>(cuts.size());
        for (int cut : cuts) {
            thresholds.add((double) cut);
        }
        List<Integer> leaves = new ArrayList<>(zoneByInterval.size());
        for (int interval = 0; interval < zoneByInterval.size(); interval++) {
            leaves.add(shallow(interval) ? SHALLOW_ZONE : zoneByInterval.get(interval) * 4);
        }
        return IndexedField.partition(y, thresholds, leaves);
    }

    List<IndexedField> slots(SelectorCompiler selectors, IrisData data, ToIntFunction<String> undergroundSlot) {
        List<Machine> deep = deepMachines();
        List<IndexedField> slots = new ArrayList<>(deep.size());
        for (int zone = 0; zone < deep.size(); zone++) {
            Machine machine = deep.get(zone);
            slots.add(states(zone, selectors).remap(state -> undergroundSlot.applyAsInt(machine.states().get(state).biome(data))));
        }
        return slots;
    }

    /** The bands of all heights: caves follow the entries above the deep zones too, where biomes do not. */
    List<CarvingBand> bands(SelectorCompiler selectors, IrisData data, int minY, int maxY) {
        if (machines.isEmpty()) {
            return List.of();
        }
        List<CarvingBand> bands = new ArrayList<>();
        int rollingTop = rollingTop();
        for (int interval = 0; interval < zoneByInterval.size(); interval++) {
            int zone = zoneByInterval.get(interval);
            int last = interval;
            while (last + 1 < zoneByInterval.size() && zoneByInterval.get(last + 1) == zone) {
                last++;
            }
            int low = interval == 0 ? minY : Math.max(minY, cuts.get(interval - 1));
            int high = last == cuts.size() ? maxY : Math.min(maxY, cuts.get(last) - 1);
            interval = last;
            if (zone < FIRST_CARVING_ZONE || high < low) {
                continue;
            }
            Machine machine = machines.get(zone - FIRST_CARVING_ZONE);
            IndexedField states = states(zone - FIRST_CARVING_ZONE, selectors);
            List<String> biomes = states.values().stream().map(state -> machine.states().get(state).biome(data)).distinct().toList();
            Field index = states.remap(state -> biomes.indexOf(machine.states().get(state).biome(data))).field();
            int roll = high == rollingTop ? Math.min(MAX_ROLL, dimension.getCarvingCeilingVariation()) : 0;
            bands.add(new CarvingBand(low, high, roll, index, biomes));
        }
        return bands;
    }

    /** Only the top of the highest band rolls, and only when every entry has a height range. */
    private int rollingTop() {
        int top = Integer.MIN_VALUE;
        for (IrisDimensionCarvingEntry entry : dimension.getCarving()) {
            if (entry == null || !entry.isEnabled()) {
                continue;
            }
            if (entry.getWorldYRange() == null) {
                return Integer.MIN_VALUE;
            }
            top = Math.max(top, (int) Math.floor(entry.getWorldYRange().getMax()));
        }
        return top;
    }

    private IndexedField states(int machine, SelectorCompiler selectors) {
        return machines.get(machine).states("biome/carving/" + machine, selectors);
    }

    /** Machines are numbered from the bottom, so the ones that reach the deep zones come first. */
    private List<Machine> deepMachines() {
        int last = CAVE_ZONE;
        for (int interval = 0; interval < zoneByInterval.size() && !shallow(interval); interval++) {
            last = Math.max(last, zoneByInterval.get(interval));
        }
        return machines.subList(0, last - CAVE_ZONE);
    }

    private boolean shallow(int interval) {
        return interval > 0 && cuts.get(interval - 1) > deepTop;
    }

    private static boolean contains(IrisDimensionCarvingEntry entry, int y) {
        IrisRange range = entry.getWorldYRange();
        return range == null || range.contains(y);
    }

    private static int clampDepth(int depth) {
        return depth <= 0 ? 0 : Math.min(depth, MAX_CHILD_DEPTH);
    }

    private record ZoneKey(int root, List<Integer> inRange) {
    }

    private record State(IrisDimensionCarvingEntry entry, int depth) {
        String biome(IrisData data) {
            return entry.getRealBiome(data).getLoadKey();
        }
    }

    private record Move(IrisDimensionCarvingEntry entry, List<Integer> nextByIndex) {
    }

    private record CarvingOption(IrisDimensionCarvingEntry entry, int rarity) implements Rarity {
        @Override
        public int getRarity() {
            return rarity;
        }
    }

    private record Machine(List<State> states, Map<Integer, Move> moves, int hops) {
        static Machine build(IrisDimensionCarvingEntry root, int y, Map<String, IrisDimensionCarvingEntry> byId, IrisData data) {
            List<State> states = new ArrayList<>();
            Map<State, Integer> ids = new HashMap<>();
            Map<Integer, Move> moves = new HashMap<>();
            int hops = clampDepth(root.getChildRecursionDepth());
            State start = new State(root, terminal(root, byId, data) ? 0 : hops);
            states.add(start);
            ids.put(start, 0);
            for (int cursor = 0; cursor < states.size(); cursor++) {
                State state = states.get(cursor);
                if (state.depth() <= 0) {
                    continue;
                }
                IrisRaritySelection<CarvingOption> selection = selection(state.entry(), byId, data);
                if (selection.size() <= 1L) {
                    continue;
                }
                List<Integer> nextByIndex = new ArrayList<>((int) selection.size());
                for (long index = 0; index < selection.size(); index++) {
                    IrisDimensionCarvingEntry chosen = selection.get(index).entry();
                    State next = chosen == state.entry() || !contains(chosen, y)
                            ? new State(state.entry(), 0)
                            : new State(chosen, Math.min(state.depth() - 1, clampDepth(chosen.getChildRecursionDepth())));
                    Integer id = ids.get(next);
                    if (id == null) {
                        id = states.size();
                        ids.put(next, id);
                        states.add(next);
                    }
                    nextByIndex.add(id);
                }
                moves.put(cursor, new Move(state.entry(), List.copyOf(nextByIndex)));
            }
            return new Machine(List.copyOf(states), Map.copyOf(moves), hops);
        }

        IndexedField states(String name, SelectorCompiler selectors) {
            IndexedField current = IndexedField.constant(0);
            for (int hop = 0; hop < hops; hop++) {
                List<Integer> movers = new ArrayList<>();
                for (int state : current.values()) {
                    if (moves.containsKey(state)) {
                        movers.add(state);
                    }
                }
                if (movers.isEmpty()) {
                    break;
                }
                Map<Integer, IndexedField> moved = new HashMap<>(movers.size() * 2);
                for (int state : movers) {
                    Move move = moves.get(state);
                    IrisDimensionCarvingEntry entry = move.entry();
                    SelectorCompiler.Selector selector = selectors.scaled(
                            entry.getChildStyle(),
                            Math.max(MINIMUM_CHILD_SHRINK_FACTOR, entry.getChildShrinkFactor()),
                            CARVING_SALT + Objects.toString(entry.getId(), "").trim().hashCode());
                    moved.put(state, selector.partition(BiomePools.selectionCuts(move.nextByIndex().size()), move.nextByIndex()));
                }
                current = IndexedField.advance(current, moved).shared(name + "/hop" + (hop + 1));
            }
            return current;
        }

        private static boolean terminal(IrisDimensionCarvingEntry entry, Map<String, IrisDimensionCarvingEntry> byId, IrisData data) {
            return entry.getChildren() == null || entry.getChildren().isEmpty() || selection(entry, byId, data).size() <= 1L;
        }

        private static IrisRaritySelection<CarvingOption> selection(IrisDimensionCarvingEntry parent, Map<String, IrisDimensionCarvingEntry> byId, IrisData data) {
            List<CarvingOption> options = new ArrayList<>();
            if (parent.getChildren() != null) {
                for (String childId : parent.getChildren()) {
                    if (childId == null || childId.isBlank()) {
                        continue;
                    }
                    IrisDimensionCarvingEntry child = byId.get(childId.trim());
                    if (child == null || !child.isEnabled()) {
                        continue;
                    }
                    IrisBiome childBiome = child.getRealBiome(data);
                    if (childBiome != null) {
                        options.add(new CarvingOption(child, Math.max(childBiome.getRarity(), 1)));
                    }
                }
            }
            options.add(new CarvingOption(parent, Math.max(parent.getRealBiome(data).getRarity(), 1)));
            return IrisRaritySelection.create(options);
        }
    }
}
