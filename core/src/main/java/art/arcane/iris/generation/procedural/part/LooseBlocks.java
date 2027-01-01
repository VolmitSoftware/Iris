/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.concurrent.IrisClassLoader;
import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonParseException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Where the blocks of an object are that look as if they float: those no side connects to the ground or to the rest of
 * the object. Measured from where the object starts, the lowest first.
 *
 * @param atEdges  those of pieces that meet the rest at an edge or corner with more than a quarter of their blocks, as the
 *                 steps of a curve and the clods of a rough wall do
 * @param dangling those of pieces that meet it there with fewer
 * @param apart    those that touch nothing
 */
public record LooseBlocks(List<IrisBlockVector> atEdges, List<IrisBlockVector> dangling, List<IrisBlockVector> apart) {
    /** How the names of blocks end that hang or grow and need no side to look held. */
    private static final List<String> HANGING = List.of("chain", "vine", "vines", "vines_plant", "lichen", "_vein", "hanging_moss", "hanging_roots",
            "bamboo", "sugar_cane", "kelp", "kelp_plant", "grass", "fern", "chorus_plant", "chorus_flower", "dripleaf", "dripleaf_stem", "cobweb");
    /** More than one block in so many has to meet the rest: in the longest row of a wheel 30 blocks across it is 2 of 7. */
    private static final int STEPS = 4;
    private static final Comparator<IrisBlockVector> LOWEST_FIRST = Comparator.comparingInt(IrisBlockVector::getBlockY)
            .thenComparingInt(IrisBlockVector::getBlockX).thenComparingInt(IrisBlockVector::getBlockZ);

    /** Whether the block looks loose when it meets others only at an edge: anything but leaves, plants, chains and dripstone. */
    public static boolean isFirm(NativeBlockState state) {
        if (state.isAirOrFluid() || state.isLeaves() || state.isFoliage() || state.isVineBlock() || IrisSpeleothems.isSpike(state)
                || ProceduralBlocks.hasProperty(state, "persistent")) {
            return false;
        }
        String name = BlockForms.nameOf(state);
        return HANGING.stream().noneMatch(name::endsWith);
    }

    public boolean isEmpty() {
        return atEdges.isEmpty() && dangling.isEmpty() && apart.isEmpty();
    }

    /** What to warn a pack's author about in the recipes whose keys start with {@code prefix}. Bakes every variant of them. */
    public static List<String> warnings(IrisData data, String prefix) {
        if (!(data.getObjectLoader() instanceof ObjectResourceLoader objects)) {
            return List.of();
        }
        return objects.procedural().definitionKeys().stream().filter(key -> key.startsWith(prefix)).sorted().toList().parallelStream()
                .flatMap(key -> IrisClassLoader.call(() -> checked(objects.procedural(), key)).stream()).toList();
    }

    private static List<String> checked(ProceduralObjectCatalog recipes, String key) {
        try {
            return recipes.variants(key).map(ResolvedProceduralObject.class::cast).map(LooseBlocks::warnings).orElse(List.of());
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Failed to look for loose blocks in " + key, failure);
            return List.of();
        }
    }

    /**
     * One line per kind of loose block; nothing for a recipe that can not be baked. The steps of a curve only count where
     * joined connects them, since set block by block they look the way they were meant to.
     */
    public static List<String> warnings(ResolvedProceduralObject recipe) {
        Map<Integer, List<IrisBlockVector>> unjoined = new TreeMap<>();
        Map<Integer, List<IrisBlockVector>> dangling = new TreeMap<>();
        Map<Integer, List<IrisBlockVector>> apart = new TreeMap<>();
        ResolvedProceduralObject joined = recipe.joined();
        try {
            for (int index = 0; index < recipe.variantCount(); index++) {
                LooseBlocks loose = recipe.looseBlocks(index);
                apart.put(index, loose.apart());
                List<IrisBlockVector> held = loose.held();
                if (!held.isEmpty()) {
                    Set<IrisBlockVector> left = Set.copyOf(joined.looseBlocks(index).held());
                    unjoined.put(index, held.stream().filter(block -> !left.contains(block)).toList());
                    dangling.put(index, loose.dangling().stream().filter(left::contains).toList());
                }
            }
        } catch (IllegalArgumentException | JsonParseException wrongRecipe) {
            return List.of();
        }
        List<String> warnings = new ArrayList<>();
        warn(warnings, recipe.key(), unjoined, "hold on only by an edge or corner", "; joined connects them");
        warn(warnings, recipe.key(), dangling, "hold on only by an edge or corner", "");
        warn(warnings, recipe.key(), apart, "touch nothing", "");
        return warnings;
    }

    /** Those that meet the rest at an edge or corner, whether steps or dangling. */
    private List<IrisBlockVector> held() {
        return Stream.concat(atEdges.stream(), dangling.stream()).sorted(LOWEST_FIRST).toList();
    }

    private static void warn(List<String> warnings, String key, Map<Integer, List<IrisBlockVector>> byVariant, String flaw, String advice) {
        byVariant.values().removeIf(List::isEmpty);
        if (byVariant.isEmpty()) {
            return;
        }
        String variants = byVariant.keySet().stream().map(index -> "#" + index).collect(Collectors.joining(", "));
        Map.Entry<Integer, List<IrisBlockVector>> first = byVariant.entrySet().iterator().next();
        IrisBlockVector lowest = first.getValue().getFirst();
        warnings.add("%s.json — blocks of %s %s; #%d has %d, the first at right %d, up %d, out %d%s".formatted(key, variants, flaw,
                first.getKey(), first.getValue().size(), lowest.getBlockX(), lowest.getBlockY(), lowest.getBlockZ(), advice));
    }

    /** The loose blocks of a finished object, which no longer knows the parts that may float. */
    public static LooseBlocks in(IrisObject object) {
        IrisBlockVector origin = object.getDetails() == null || object.getDetails().origin() == null ? new IrisBlockVector(0, 0, 0) : object.getDetails().origin();
        Map<Long, NativeBlockState> blocks = new HashMap<>();
        object.getBlocks().forEach((position, state) -> blocks.put(key(position, origin), state));
        return in(blocks, object.getAttachmentSupports().keySet().stream().map(position -> key(position, origin)).collect(Collectors.toSet()));
    }

    /** The loose ones among {@code blocks}, leaving out those {@code excused}. */
    static LooseBlocks in(Map<Long, NativeBlockState> blocks, Set<Long> excused) {
        return new Pieces(blocks, excused).loose();
    }

    private static long key(IrisBlockVector position, IrisBlockVector origin) {
        return PartCanvas.key(position.getBlockX() - origin.getBlockX(), position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ());
    }

    /**
     * An object taken apart into the pieces its blocks form when only their sides hold them together. Rows of
     * stairs, and of slabs, also hold on to the row above and below, the way a roof does.
     */
    private static final class Pieces {
        /** Every block, and whether it is one that can be loose. */
        private final Map<Long, Boolean> firm = new TreeMap<>();
        /** Those that fill their space up to an edge, so others can meet them there. */
        private final Set<Long> wide = new HashSet<>();
        private final Set<Long> stairs = new HashSet<>();
        private final Set<Long> slabs = new HashSet<>();
        private final Set<Long> ground;
        private final Map<Long, Integer> pieces = new HashMap<>();
        private final List<List<Long>> blocks = new ArrayList<>();
        private final Set<Integer> held = new HashSet<>();

        Pieces(Map<Long, NativeBlockState> states, Set<Long> excused) {
            states.forEach((key, state) -> {
                if (!state.isAir()) {
                    add(key, state, excused.contains(key));
                }
            });
            ground = hangs(states) ? Set.of() : ground();
            for (long key : firm.keySet()) {
                if (!pieces.containsKey(key)) {
                    collect(key);
                }
            }
            if (held.isEmpty() && !blocks.isEmpty()) {
                int largest = 0;
                for (int piece = 1; piece < blocks.size(); piece++) {
                    if (blocks.get(piece).size() > blocks.get(largest).size()) {
                        largest = piece;
                    }
                }
                held.add(largest);
            }
        }

        private void add(long key, NativeBlockState state, boolean isExcused) {
            boolean isFirm = isFirm(state);
            firm.put(key, isFirm && !isExcused);
            String name = BlockForms.nameOf(state);
            boolean isStair = name.endsWith("_stairs");
            boolean isSlab = name.endsWith("_slab");
            if (isStair) {
                stairs.add(key);
            }
            if (isSlab) {
                slabs.add(key);
            }
            if (isFirm && (isStair || isSlab || BlockForms.fillsBlock(state))) {
                wide.add(key);
            }
        }

        /** Whether only chains reach the top, so the object hangs from them and stands on no ground. */
        private static boolean hangs(Map<Long, NativeBlockState> states) {
            int highest = states.keySet().stream().mapToInt(PartCanvas::y).max().orElse(0);
            return states.entrySet().stream().filter(block -> PartCanvas.y(block.getKey()) == highest)
                    .allMatch(block -> BlockForms.nameOf(block.getValue()).endsWith("chain"));
        }

        /** The positions below the object's start that earth can fill: those a way from outside leads to, past none of its blocks. */
        private Set<Long> ground() {
            int lowest = Math.min(0, firm.keySet().stream().mapToInt(PartCanvas::y).min().orElse(0)) - 1;
            int west = firm.keySet().stream().mapToInt(PartCanvas::x).min().orElse(0) - 1;
            int east = firm.keySet().stream().mapToInt(PartCanvas::x).max().orElse(0) + 1;
            int north = firm.keySet().stream().mapToInt(PartCanvas::z).min().orElse(0) - 1;
            int south = firm.keySet().stream().mapToInt(PartCanvas::z).max().orElse(0) + 1;
            long outside = PartCanvas.key(west, lowest, north);
            Set<Long> ground = new HashSet<>(Set.of(outside));
            Deque<Long> open = new ArrayDeque<>(ground);
            while (!open.isEmpty()) {
                for (long next : around(open.poll(), 1, 1)) {
                    int x = PartCanvas.x(next);
                    int y = PartCanvas.y(next);
                    int z = PartCanvas.z(next);
                    if (y >= lowest && y < 0 && x >= west && x <= east && z >= north && z <= south && !firm.containsKey(next) && ground.add(next)) {
                        open.add(next);
                    }
                }
            }
            return ground;
        }

        /** Gathers a piece from one of its blocks, and holds it where the ground touches it. */
        private void collect(long start) {
            int piece = blocks.size();
            List<Long> found = new ArrayList<>();
            Deque<Long> open = new ArrayDeque<>(List.of(start));
            pieces.put(start, piece);
            while (!open.isEmpty()) {
                long key = open.poll();
                found.add(key);
                if (PartCanvas.y(key) <= 0 && around(key, 1, 1).stream().anyMatch(ground::contains)) {
                    held.add(piece);
                }
                for (long next : around(key, 1, stairs.isEmpty() && slabs.isEmpty() ? 1 : 2)) {
                    if (firm.containsKey(next) && (isSide(key, next) || isNextRow(key, next)) && pieces.putIfAbsent(next, piece) == null) {
                        open.add(next);
                    }
                }
            }
            blocks.add(found);
        }

        private static boolean isSide(long key, long other) {
            return Math.abs(PartCanvas.x(key) - PartCanvas.x(other)) + Math.abs(PartCanvas.y(key) - PartCanvas.y(other))
                    + Math.abs(PartCanvas.z(key) - PartCanvas.z(other)) == 1;
        }

        private boolean isNextRow(long key, long other) {
            return PartCanvas.y(key) != PartCanvas.y(other)
                    && (stairs.contains(key) || stairs.contains(other) || slabs.contains(key) && slabs.contains(other));
        }

        LooseBlocks loose() {
            List<IrisBlockVector> atEdges = new ArrayList<>();
            List<IrisBlockVector> dangling = new ArrayList<>();
            List<IrisBlockVector> apart = new ArrayList<>();
            for (int piece = 0; piece < blocks.size(); piece++) {
                if (held.contains(piece)) {
                    continue;
                }
                List<Long> loose = blocks.get(piece).stream().filter(firm::get).toList();
                long meeting = blocks.get(piece).stream().filter(this::meetsAnother).count();
                List<IrisBlockVector> found = meeting == 0 ? apart : meeting * STEPS > loose.size() ? atEdges : dangling;
                loose.stream().map(key -> new IrisBlockVector(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key))).forEach(found::add);
            }
            atEdges.sort(LOWEST_FIRST);
            dangling.sort(LOWEST_FIRST);
            apart.sort(LOWEST_FIRST);
            return new LooseBlocks(atEdges, dangling, apart);
        }

        private boolean meetsAnother(long key) {
            int own = pieces.get(key);
            return wide.contains(key) && around(key, 2, 3).stream().anyMatch(next -> wide.contains(next) && pieces.get(next) != own);
        }

        /** The neighbours of a block that differ from it along so many axes. */
        private static List<Long> around(long key, int least, int most) {
            List<Long> around = new ArrayList<>();
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        int axes = Math.abs(x) + Math.abs(y) + Math.abs(z);
                        if (axes >= least && axes <= most) {
                            around.add(PartCanvas.key(PartCanvas.x(key) + x, PartCanvas.y(key) + y, PartCanvas.z(key) + z));
                        }
                    }
                }
            }
            return around;
        }
    }
}
