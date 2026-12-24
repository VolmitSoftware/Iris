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

import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonParseException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The blocks of an object that look as if they float: those no side connects to the ground or to the rest of the object.
 *
 * @param atEdges how many meet the rest only at an edge or corner
 * @param apart   how many touch nothing
 * @param first   where the lowest of them is, measured from where the object starts; null when there are none
 */
public record LooseBlocks(int atEdges, int apart, IrisBlockVector first) {
    /** How the names of blocks end that hang or grow and need no side to look held. */
    private static final List<String> HANGING = List.of("chain", "vine", "vines", "vines_plant", "lichen", "_vein", "hanging_moss", "hanging_roots",
            "bamboo", "sugar_cane", "kelp", "kelp_plant", "grass", "fern", "chorus_plant", "chorus_flower", "dripleaf", "dripleaf_stem", "cobweb");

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
        return atEdges + apart == 0;
    }

    /** What to warn a pack's author about in the recipes whose keys start with {@code prefix}. Bakes every variant of them. */
    public static List<String> warnings(IrisData data, String prefix) {
        if (!(data.getObjectLoader() instanceof ObjectResourceLoader objects)) {
            return List.of();
        }
        return objects.procedural().definitionKeys().stream().filter(key -> key.startsWith(prefix)).sorted().toList().parallelStream()
                .flatMap(key -> checked(objects.procedural(), key).stream()).toList();
    }

    private static List<String> checked(ProceduralObjectCatalog recipes, String key) {
        try {
            return recipes.variants(key).map(LooseBlocks::warnings).orElse(List.of());
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Failed to look for loose blocks in " + key, failure);
            return List.of();
        }
    }

    /** One line per kind of loose block; nothing for a recipe that can not be baked. */
    public static List<String> warnings(ProceduralVariants recipe) {
        List<LooseBlocks> variants = new ArrayList<>();
        try {
            for (int index = 0; index < recipe.variantCount(); index++) {
                variants.add(in(recipe.previewVariant(index)));
            }
        } catch (IllegalArgumentException | JsonParseException wrongRecipe) {
            return List.of();
        }
        return warnings(recipe.key(), variants);
    }

    /** One line per kind of loose block among the variants of the recipe {@code key}, given in their order. */
    public static List<String> warnings(String key, List<LooseBlocks> variants) {
        List<Integer> atEdges = new ArrayList<>();
        List<Integer> apart = new ArrayList<>();
        for (int index = 0; index < variants.size(); index++) {
            if (variants.get(index).atEdges() > 0) {
                atEdges.add(index);
            }
            if (variants.get(index).apart() > 0) {
                apart.add(index);
            }
        }
        List<String> warnings = new ArrayList<>();
        if (!atEdges.isEmpty()) {
            warnings.add(key + ".json — blocks of " + named(atEdges) + " hold on only by an edge or corner; joined connects them");
        }
        if (!apart.isEmpty()) {
            warnings.add(key + ".json — blocks of " + named(apart) + " touch nothing");
        }
        return warnings;
    }

    private static String named(List<Integer> variants) {
        return variants.stream().map(index -> "#" + index).collect(Collectors.joining(", "));
    }

    /** The loose blocks of a variant; none when it baked no blocks. */
    public static LooseBlocks in(Optional<IrisObject> variant) {
        return variant.map(LooseBlocks::in).orElseGet(() -> new LooseBlocks(0, 0, null));
    }

    public static LooseBlocks in(IrisObject object) {
        IrisBlockVector origin = object.getDetails() == null ? new IrisBlockVector(0, 0, 0) : object.getDetails().origin();
        Set<Long> attached = new HashSet<>();
        for (IrisBlockVector decoration : object.getAttachmentSupports().keySet()) {
            attached.add(key(decoration, origin));
        }
        Map<Long, Boolean> firm = new TreeMap<>();
        Set<Long> stairs = new HashSet<>();
        Set<Long> slabs = new HashSet<>();
        object.getBlocks().forEach((position, state) -> {
            if (!state.isAirOrFluid()) {
                long key = key(position, origin);
                firm.put(key, isFirm(state) && !attached.contains(key));
                String name = BlockForms.nameOf(state);
                if (name.endsWith("_stairs")) {
                    stairs.add(key);
                } else if (name.endsWith("_slab")) {
                    slabs.add(key);
                }
            }
        });
        return new Pieces(firm, stairs, slabs).loose();
    }

    private static long key(IrisBlockVector position, IrisBlockVector origin) {
        return PartCanvas.key(position.getBlockX() - origin.getBlockX(), position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ());
    }

    /**
     * An object taken apart into the pieces its blocks form when only their sides hold them together. Rows of
     * stairs, and of slabs, also hold on to the row above and below, the way a roof does.
     */
    private static final class Pieces {
        /** Every block, and whether it is a firm one. */
        private final Map<Long, Boolean> firm;
        private final Set<Long> stairs;
        private final Set<Long> slabs;
        private final Map<Long, Integer> pieces = new HashMap<>();
        private final List<List<Long>> blocks = new ArrayList<>();
        private final Set<Integer> held = new HashSet<>();

        Pieces(Map<Long, Boolean> firm, Set<Long> stairs, Set<Long> slabs) {
            this.firm = firm;
            this.stairs = stairs;
            this.slabs = slabs;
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

        /** Gathers a piece from one of its blocks. One that reaches down to where the object starts stands on the ground. */
        private void collect(long start) {
            int piece = blocks.size();
            List<Long> found = new ArrayList<>();
            Deque<Long> open = new ArrayDeque<>(List.of(start));
            pieces.put(start, piece);
            while (!open.isEmpty()) {
                long key = open.poll();
                found.add(key);
                if (PartCanvas.y(key) <= 0) {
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
            int atEdges = 0;
            int apart = 0;
            Long lowest = null;
            for (int piece = 0; piece < blocks.size(); piece++) {
                List<Long> own = held.contains(piece) ? List.of() : blocks.get(piece).stream().filter(firm::get).toList();
                boolean meetsOthers = own.stream().anyMatch(this::meetsAnother);
                atEdges += meetsOthers ? own.size() : 0;
                apart += meetsOthers ? 0 : own.size();
                for (long key : own) {
                    if (lowest == null || PartCanvas.y(key) < PartCanvas.y(lowest)) {
                        lowest = key;
                    }
                }
            }
            return new LooseBlocks(atEdges, apart, lowest == null ? null
                    : new IrisBlockVector(PartCanvas.x(lowest), PartCanvas.y(lowest), PartCanvas.z(lowest)));
        }

        private boolean meetsAnother(long key) {
            int own = pieces.get(key);
            return around(key, 2, 3).stream().anyMatch(next -> firm.getOrDefault(next, false) && pieces.get(next) != own);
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
