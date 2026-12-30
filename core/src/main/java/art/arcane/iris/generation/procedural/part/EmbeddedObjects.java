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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectCompat;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The objects a recipe places as parts, copied block by block onto its canvas. */
public final class EmbeddedObjects {
    /** The role of an object's blocks unless its part names one, so the recipe's own materials leave them alone. */
    private static final String OBJECT_ROLE = "object";
    private static final IrisObjectRotation[] TURNS = {
            IrisObjectRotation.of(0, 0, 0), IrisObjectRotation.of(0, -90, 0),
            IrisObjectRotation.of(0, -180, 0), IrisObjectRotation.of(0, -270, 0)};

    private final String path;
    private final ProceduralObject definition;
    private final IrisData data;
    private final Map<List<String>, KList<String>> placeable = new ConcurrentHashMap<>();
    private volatile boolean sound;

    EmbeddedObjects(String path, ProceduralObject definition, IrisData data) {
        this.path = path;
        this.definition = definition;
        this.data = data;
    }

    /** The role the blocks of an object part get. */
    public static String roleOf(ProceduralPart part) {
        return part.role() == null || part.role().isBlank() ? OBJECT_ROLE : part.role();
    }

    /** Refuses a recipe that contains itself, which would never finish baking. */
    void requireSound() {
        if (sound) {
            return;
        }
        String problem = nestingProblem(path, definition, name -> data.getProceduralObjectLoader() == null ? null
                : data.getProceduralObjectLoader().load(name, false));
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        sound = true;
    }

    /** What is wrong with the objects a recipe places inside itself, and those inside them; null when nothing is. */
    public static String nestingProblem(String path, ProceduralObject definition, Function<String, ProceduralObject> definitions) {
        try {
            nesting(path, definition, definitions, new ArrayDeque<>(), new HashMap<>());
            return null;
        } catch (IllegalArgumentException problem) {
            return problem.getMessage();
        }
    }

    private static int nesting(String path, ProceduralObject definition, Function<String, ProceduralObject> definitions,
                               Deque<String> open, Map<String, Integer> known) {
        if (open.contains(path)) {
            List<String> loop = new ArrayList<>(open);
            loop.add(path);
            throw new IllegalArgumentException("Object contains itself: " + String.join(" > ", loop.subList(loop.indexOf(path), loop.size())));
        }
        Integer depth = known.get(path);
        if (depth != null || definition == null) {
            return depth == null ? 0 : depth;
        }
        open.addLast(path);
        int deepest = 0;
        for (String embedded : embeddedPaths(definition)) {
            deepest = Math.max(deepest, 1 + nesting(embedded, definitions.apply(embedded), definitions, open, known));
        }
        open.removeLast();
        if (deepest > PackLimits.MAX_PROCEDURAL_OBJECT_DEPTH) {
            throw new IllegalArgumentException("Objects are nested more than " + PackLimits.MAX_PROCEDURAL_OBJECT_DEPTH + " deep in " + path);
        }
        known.put(path, deepest);
        return deepest;
    }

    private static TreeSet<String> embeddedPaths(ProceduralObject definition) {
        TreeSet<String> paths = new TreeSet<>();
        for (ProceduralPart root : definition.parts()) {
            for (ProceduralPart part : ProceduralPart.withAllInside(root)) {
                if (part.object() != null) {
                    part.object().place().stream().filter(ProceduralObjectCatalog::isProceduralKey)
                            .map(ProceduralObjectCatalog::definitionPath).filter(name -> !name.isEmpty()).forEach(paths::add);
                }
            }
        }
        return paths;
    }

    /** What a host's theme can change about the recipe and every recipe it places. */
    ThemeUse themeUse() {
        ThemeUse use = ThemeUse.of(definition, data.getGson());
        Set<String> seen = new HashSet<>(Set.of(path));
        Deque<String> open = new ArrayDeque<>(embeddedPaths(definition));
        while (!open.isEmpty()) {
            String name = open.poll();
            ProceduralObject embedded = seen.add(name) ? data.getProceduralObjectLoader().load(name, false) : null;
            if (embedded != null) {
                use = use.and(ThemeUse.of(embedded, data.getGson()));
                open.addAll(embeddedPaths(embedded));
            }
        }
        return use;
    }

    /** The objects of the part this server has the blocks for. */
    private KList<String> placeable(PartObject part) {
        return placeable.computeIfAbsent(part.place(), place -> IrisObjectCompat.survivors(place, new KList<>(), data,
                ProceduralObjectCatalog.KEY_PREFIX + path, new KList<>()));
    }

    /** The objects as one variant with this theme places them; {@code theme} may be null. */
    Drawn drawnWith(ProceduralTheme theme) {
        return new Drawn(theme);
    }

    /** Places objects for one variant, keeping those it had to bake for its theme. */
    final class Drawn {
        private final ProceduralTheme theme;
        private record Instance(String key, Map<String, Double> values) {}
        private final Map<Instance, java.util.Optional<IrisObject>> instances = new HashMap<>();

        private Drawn(ProceduralTheme theme) {
            this.theme = theme;
        }

        /** Copies one of the part's objects onto the canvas; null when it has no blocks. */
        PartShape place(PartObject part, String role, PartSpot spot, PartFill fill, RNG rng) {
            IrisObject picked = pick(part, rng);
            if (picked == null || picked.getBlocks().isEmpty()) {
                return null;
            }
            IrisObject object = part.mirror().drawn(picked, rng);
            double facing = part.facing() != null ? part.facing().sample(rng, spot.parentT()) : spot.hasOutward() ? spot.outward() : 0;
            PartFill painted = role == null || role.isBlank() ? fill.withRole(fill.canvas().role(OBJECT_ROLE)) : fill;
            return new Copy(object, Math.floorMod(-Math.round(facing / 90), 4), spot, painted).draw();
        }

        private IrisObject pick(PartObject part, RNG rng) {
            if (part.place().isEmpty()) {
                throw new IllegalArgumentException("An object part names no objects to place");
            }
            KList<String> place = placeable(part);
            if (place.isEmpty()) {
                return null;
            }
            String key = place.get(rng.i(place.size()));
            IrisObject object = data.loadObject(key, rng);
            if (object == null) {
                throw new IllegalArgumentException("Unknown object " + key);
            }
            ProceduralVariants recipe = object.getRecipe();
            if (!(recipe instanceof ResolvedProceduralObject resolved)) {
                if (!part.inputs().isEmpty()) throw new IllegalArgumentException("Saved object has no generator inputs: " + key);
                return object;
            }
            ProceduralTheme applied = theme != null && resolved.isChangedBy(theme) ? theme : null;
            if (applied == null && part.inputs().isEmpty()) return object;
            Map<String, Double> values = new HashMap<>();
            for (InstanceInput input : part.inputs()) {
                if (input == null || input.value() == null || !resolved.takes(input.name())) {
                    throw new IllegalArgumentException("Invalid generator input for " + key);
                }
                if (values.put(input.name(), input.value().sample(rng, 0)) != null) {
                    throw new IllegalArgumentException("Duplicate input " + input.name() + " for " + key);
                }
            }
            Instance instance = new Instance(object.getLoadKey(), Map.copyOf(values));
            return instances.computeIfAbsent(instance, ignored -> resolved.instanced(object, applied, instance.values())).orElse(null);
        }
    }

    /** One object on its way onto the canvas, turned clockwise about its origin. */
    private static final class Copy {
        private final IrisObject object;
        private final int quarters;
        private final PartFill fill;
        private final int[] origin;
        private final int[] target;
        private final LongOpenHashSet placed = new LongOpenHashSet();

        Copy(IrisObject object, int quarters, PartSpot spot, PartFill fill) {
            this.object = object;
            this.quarters = quarters;
            this.fill = fill;
            this.origin = originOf(object);
            this.target = new int[]{(int) Math.round(spot.origin()[0]), (int) Math.round(spot.origin()[1]), (int) Math.round(spot.origin()[2])};
        }

        /** Where a recipe starts from; for a saved object, the middle of its lowest layer. */
        private static int[] originOf(IrisObject object) {
            if (object.getDetails() != null && object.getDetails().origin() != null) {
                IrisBlockVector origin = object.getDetails().origin();
                return new int[]{origin.getBlockX(), origin.getBlockY(), origin.getBlockZ()};
            }
            int[] lowest = {Integer.MAX_VALUE};
            object.getBlocks().forEach((position, state) -> {
                if (!B.isAir(state)) {
                    lowest[0] = Math.min(lowest[0], position.getBlockY());
                }
            });
            return new int[]{0, lowest[0] == Integer.MAX_VALUE ? 0 : lowest[0], 0};
        }

        private int[] onCanvas(IrisBlockVector position) {
            int x = position.getBlockX() - origin[0];
            int z = position.getBlockZ() - origin[2];
            for (int turn = 0; turn < quarters; turn++) {
                int turned = -z;
                z = x;
                x = turned;
            }
            return new int[]{target[0] + x, target[1] + position.getBlockY() - origin[1], target[2] + z};
        }

        private long key(IrisBlockVector position) {
            int[] at = onCanvas(position);
            return PartCanvas.key(at[0], at[1], at[2]);
        }

        PartShape draw() {
            PartCanvas canvas = fill.canvas();
            fill.canvas().sample(object.getBlocks().size());
            ObjectDetails details = object.getDetails();
            if (fill.mode() == PartMode.ADD) {
                object.getBlocks().forEach((position, state) -> {
                    if (B.isAir(state)) {
                        clear(position);
                    }
                });
                if (details != null) {
                    details.cleared().forEach(this::clear);
                }
            }
            int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            object.getBlocks().forEach((position, state) -> {
                if (B.isAir(state)) {
                    return;
                }
                int[] at = onCanvas(position);
                for (int axis = 0; axis < 3; axis++) {
                    low[axis] = Math.min(low[axis], at[axis]);
                    high[axis] = Math.max(high[axis], at[axis]);
                }
                NativeBlockState turned = quarters == 0 ? state : TURNS[quarters].rotate(state, 0, 0, 0);
                if (fill.place(at[0], at[1], at[2], 0, 0, PartCanvas.Axis.NONE)) {
                    long key = PartCanvas.key(at[0], at[1], at[2]);
                    canvas.keep(key, turned == null ? state : turned);
                    placed.add(key);
                }
            });
            if (fill.mode() != PartMode.CARVE) {
                carryOver(canvas, details);
            }
            return low[0] > high[0] ? null : new BuiltShape(new BuildBox(low[0], low[1], low[2], high[0], high[1], high[2]));
        }

        private void clear(IrisBlockVector position) {
            int[] at = onCanvas(position);
            fill.canvas().clear(at[0], at[1], at[2]);
        }

        /** What the object holds besides blocks, for each block this copy placed. */
        private void carryOver(PartCanvas canvas, ObjectDetails details) {
            object.getStates().forEach((position, tile) -> {
                if (placed.contains(key(position))) {
                    canvas.hold(key(position), tile.clone());
                }
            });
            object.getAttachmentSupports().forEach((position, support) -> {
                if (placed.contains(key(position))) {
                    canvas.support(key(position), key(support));
                }
            });
            if (details == null) {
                return;
            }
            details.fixtures().forEach((position, fixture) -> {
                if (placed.contains(key(position))) {
                    canvas.build(key(position), new BuildBlock(null, null, BlockShape.FULL, fixture, null));
                }
            });
            for (ObjectAnchor anchor : details.anchors()) {
                canvas.anchor(new PartCanvas.CanvasAnchor(anchor.name(), key(anchor.position()), anchor.facing().turned(quarters)));
            }
        }
    }
}
