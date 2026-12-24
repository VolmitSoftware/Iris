/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BakeProfile;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlock;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.ProceduralShape;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.math.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Bakes one variant of a procedural object: grows its parts, paints them, wears them down, finishes their edges, decorates them and settles the leaves. */
final class ObjectBaker {
    private static final long DECORATION_SEED_SALT = 77777L;
    private static final long RULE_SEED_SALT = 4111L;
    private static final long WEAR_SEED_SALT = 60013L;
    private static final long SINK_SEED_SALT = 80021L;
    /** How much of the masonry of a wholly decayed drawing shows its age. */
    private static final double AGED = 0.6D;
    private static final int AGE_PATCH = 5;

    private ObjectBaker() {
    }

    static ProceduralShape bake(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        ProceduralObject definition = recipe.definition();
        BakedBlocks baked = bakeBlocks(recipe, objects, rng, blocks, profile);
        if (baked == null || baked.painted().isEmpty()) return null;
        var placed = baked.placed();
        ProceduralBlocks.Anchor anchor = baked.anchor();
        ProceduralShape shape = ProceduralBlocks.assemble(placed, anchor);
        var attachments = new LinkedHashMap<IrisBlockVector, IrisBlockVector>();
        baked.canvas().supports().forEach((key, support) -> attachments.put(
                position(anchor.place(baked.sunkPosition(key))), position(anchor.place(baked.sunkPosition(support)))));
        TreeGrounding grounding = null;
        if (definition.rootRole() != null) {
            var roots = new ArrayList<TreeGrounding.Root>();
            var canopy = new HashSet<TreeGrounding.Cell>();
            for (var entry : baked.painted().entrySet()) {
                long key = entry.getKey();
                var cell = baked.canvas().get(key);
                if (cell == null || baked.canvas().decoration(key) >= 0) continue;
                var point = anchor.place(baked.sunkPosition(key));
                String role = baked.canvas().roleName(cell.role());
                if (definition.rootRole().equals(role) && PartCanvas.y(key) <= 0) {
                    roots.add(new TreeGrounding.Root(point.x(), point.y(), point.z(), entry.getValue()));
                } else if (role.equals(definition.canopyRole())) {
                    canopy.add(new TreeGrounding.Cell(point.x(), point.y(), point.z()));
                }
            }
            if (roots.isEmpty()) throw new IllegalArgumentException("No root blocks at or below the base");
            grounding = TreeGrounding.create(roots, definition.rootExtension(), canopy);
        }
        return new ProceduralShape(shape.width(), shape.height(), shape.depth(), shape.blocks(), grounding, attachments,
                details(baked, anchor), tiles(baked, anchor), stands(baked, anchor));
    }

    private static Map<IrisBlockVector, Integer> stands(BakedBlocks baked, ProceduralBlocks.Anchor anchor) {
        PartCanvas canvas = baked.canvas();
        Map<Long, Integer> grown = canvas.stands().blocks(canvas);
        if (grown.isEmpty()) {
            return Map.of();
        }
        Map<IrisBlockVector, Integer> stands = new HashMap<>();
        for (long key : baked.painted().keySet()) {
            Integer stand = grown.get(canvas.get(key) == null ? canvas.supports().getOrDefault(key, key) : key);
            if (stand != null) {
                stands.put(position(anchor.place(baked.sunkPosition(key))), stand);
            }
        }
        return stands;
    }

    /**
     * Paints and finishes a canvas that was drawn without a recipe. It may consist of cleared positions alone.
     *
     * @param overgrowth what grows over it as it decays, only where the canvas was cleared
     */
    static ProceduralShape drawn(PartCanvas canvas, List<ProceduralMaterial> materials, List<ProceduralDecoration> overgrowth, VariantLook look,
                                 ObjectBuilder blocks, long seed) {
        Map<Long, NativeBlockState> painted = new MaterialPainter(canvas, materials, blocks, seed, seed + RULE_SEED_SALT).paint();
        if (look.decay() > 0) {
            age(canvas, painted, look.decay(), blocks, seed + WEAR_SEED_SALT);
        }
        DetailPass.apply(canvas, painted, materials, blocks);
        if (look.decay() > 0 && !overgrowth.isEmpty()) {
            Set<Long> built = Set.copyOf(painted.keySet());
            int lowest = canvas.cleared().stream().mapToInt(PartCanvas::y).min().orElse(0);
            new Decorator(canvas, painted, blocks, seed, lowest, look).overgrow(overgrowth, look.decay(), seed + DECORATION_SEED_SALT, (key, state, used) -> true);
            painted.keySet().removeIf(key -> !built.contains(key) && !canvas.cleared().contains(key));
        }
        LeafDecay.persistLeaves(painted, blocks);
        BakedBlocks baked = new BakedBlocks(canvas, painted, 0);
        ProceduralBlocks.Anchor anchor = baked.anchor();
        ProceduralShape shape = ProceduralBlocks.assemble(baked.placed(), anchor);
        return new ProceduralShape(shape.width(), shape.height(), shape.depth(), shape.blocks(), null, Map.of(), details(baked, anchor), Map.of(), Map.of());
    }

    /** Turns patches of masonry to its cracked and mossy relatives. */
    private static void age(PartCanvas canvas, Map<Long, NativeBlockState> painted, double decay, ObjectBuilder blocks, long seed) {
        painted.replaceAll((key, state) -> {
            BuildBlock built = canvas.built(key);
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            if (built == null || built.block() != null || PartNoise.hash(x, y, z, seed) >= decay * AGED) {
                return state;
            }
            return blocks.worn(state, PartNoise.patches(x, y, z, AGE_PATCH, seed) < 0.5D ? BlockForms.Weathering.CRACKED : BlockForms.Weathering.MOSSY);
        });
    }

    /** The contents saved objects placed as parts brought along. */
    private static Map<IrisBlockVector, TileData> tiles(BakedBlocks baked, ProceduralBlocks.Anchor anchor) {
        Map<IrisBlockVector, TileData> tiles = new HashMap<>();
        baked.canvas().tiles().forEach((key, tile) -> {
            if (baked.painted().containsKey(key)) {
                tiles.put(position(anchor.place(baked.sunkPosition(key))), tile);
            }
        });
        return tiles;
    }

    private static ObjectDetails details(BakedBlocks baked, ProceduralBlocks.Anchor anchor) {
        PartCanvas canvas = baked.canvas();
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        Map<Long, ObjectFixture> held = canvas.held();
        held.forEach((key, fixture) -> {
            NativeBlockState state = baked.painted().get(key);
            if (state == null) {
                return;
            }
            fixtures.put(position(anchor.place(baked.sunkPosition(key))), fixture);
            Long half = otherChestHalf(key, state, baked.painted());
            if (half != null && !fixture.loot().isEmpty() && !held.containsKey(half)) {
                fixtures.put(position(anchor.place(baked.sunkPosition(half))), new ObjectFixture(fixture.loot(), null, null, List.of()));
            }
        });
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (long key : canvas.cleared()) {
            if (!baked.painted().containsKey(key)) {
                cleared.add(position(anchor.place(baked.sunkPosition(key))));
            }
        }
        List<ObjectAnchor> anchors = new ArrayList<>();
        for (PartCanvas.CanvasAnchor named : canvas.anchors()) {
            anchors.add(new ObjectAnchor(named.name(), position(anchor.place(baked.sunkPosition(named.key()))), named.facing()));
        }
        boolean shaped = new HashSet<>(baked.painted().values()).stream().anyMatch(BlockForms::hasShape);
        return new ObjectDetails(position(anchor.place(new Vector3i(0, 0, 0))), fixtures, cleared, anchors, shaped);
    }

    /** The other half of a double chest. The game fills one of the two, so both have to know the loot. */
    private static Long otherChestHalf(long key, NativeBlockState state, Map<Long, NativeBlockState> painted) {
        String half = ProceduralBlocks.propertyValue(state, "type");
        String facing = ProceduralBlocks.propertyValue(state, "facing");
        if (facing == null || !"left".equals(half) && !"right".equals(half)) {
            return null;
        }
        BlockFace side = BlockFace.valueOf(facing.toUpperCase(Locale.ROOT)).turned("left".equals(half) ? 1 : -1);
        long other = PartCanvas.key(PartCanvas.x(key) + side.stepX(), PartCanvas.y(key), PartCanvas.z(key) + side.stepZ());
        NativeBlockState beside = painted.get(other);
        return beside != null && ("left".equals(half) ? "right" : "left").equals(ProceduralBlocks.propertyValue(beside, "type"))
                && facing.equals(ProceduralBlocks.propertyValue(beside, "facing")) ? other : null;
    }

    private static IrisBlockVector position(ProceduralBlock block) {
        return new IrisBlockVector(block.x(), block.y(), block.z());
    }

    /** Bakes the variant {@code rng} draws, the same as {@link #bake}, and tells which part placed each of its blocks. */
    static PartTrace trace(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng, ObjectBuilder blocks) {
        BakedBlocks baked = bakeBlocks(recipe, objects, rng, blocks, BakeProfile.NONE);
        if (baked == null) {
            return PartTrace.EMPTY;
        }
        ProceduralBlocks.Anchor anchor = baked.anchor();
        Map<Long, Integer> partsByBlock = new HashMap<>();
        Map<Long, String> sources = new HashMap<>();
        PartCanvas canvas = baked.canvas();
        for (long key : baked.painted().keySet()) {
            ProceduralBlock position = anchor.place(baked.sunkPosition(key));
            long local = PartCanvas.key(position.x(), position.y(), position.z());
            if (canvas.decoration(key) >= 0) {
                int decoration = canvas.decoration(key);
                sources.put(local, decoration < Decorator.OVERGROWTH ? "decorations[" + decoration + "]"
                        : "wear.overgrowth[" + (decoration - Decorator.OVERGROWTH) + "]");
                continue;
            }
            PartCanvas.Cell cell = canvas.get(key);
            partsByBlock.put(local, cell.part());
            String rule = canvas.rule(key) < 0 ? "base" : "rules[" + canvas.rule(key) + "]";
            sources.put(local, recipe.outline().pathOf(cell.part()) + " · " + canvas.roleName(cell.role()) + " · " + rule);
        }
        return new PartTrace(partsByBlock, sources);
    }

    private static BakedBlocks bakeBlocks(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng, ObjectBuilder blocks,
                                          BakeProfile profile) {
        ProceduralObject definition = recipe.definition();
        List<ProceduralMaterial> materials = recipe.materials();
        PartCanvas canvas = new PartCanvas();
        long variantSeed = rng.nextLong();
        new PartGrower(canvas, recipe, objects).growRoots(variantSeed);
        profile.lap(BakeProfile.Stage.PARTS);
        if (canvas.isEmpty()) {
            return null;
        }

        Map<Long, NativeBlockState> painted = new MaterialPainter(canvas, materials, blocks, definition.seed(),
                variantSeed + RULE_SEED_SALT).paint();
        if (EdgeJoiner.join(canvas, painted)) {
            painted = new MaterialPainter(canvas, materials, blocks, definition.seed(), variantSeed + RULE_SEED_SALT).paint();
        }
        if (painted.isEmpty()) return null;
        int sinkDepth = sinkDepth(painted, definition.sink().sample(new RNG(variantSeed + SINK_SEED_SALT), 0));
        profile.lap(BakeProfile.Stage.PAINT);
        if (recipe.decay() > 0) {
            WearPass.apply(canvas, painted, recipe, sinkDepth, blocks, variantSeed + WEAR_SEED_SALT);
            if (painted.isEmpty()) return null;
        }
        DetailPass.apply(canvas, painted, materials, blocks);
        new Decorator(canvas, painted, blocks, definition.seed(), sinkDepth, recipe)
                .decorate(definition.decorations(), variantSeed + DECORATION_SEED_SALT);
        profile.lap(BakeProfile.Stage.DECORATE);
        if (definition.leafDecay()) {
            LeafDecay.supportLeaves(painted, blocks);
        } else {
            LeafDecay.persistLeaves(painted, blocks);
        }
        if (definition.waterlogged()) {
            waterlog(painted, blocks);
        }
        profile.lap(BakeProfile.Stage.LEAVES);
        return new BakedBlocks(canvas, painted, sinkDepth);
    }

    private static void waterlog(Map<Long, NativeBlockState> painted, ObjectBuilder blocks) {
        painted.replaceAll((key, state) -> "false".equals(ProceduralBlocks.propertyValue(state, "waterlogged"))
                ? blocks.withPropertyIfAccepted(state, "waterlogged", "true") : state);
    }

    /** How far the object sinks: a fraction of its height. Heights below it end up underground. */
    private static int sinkDepth(Map<Long, NativeBlockState> painted, double sink) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (long key : painted.keySet()) {
            lowest = Math.min(lowest, PartCanvas.y(key));
            highest = Math.max(highest, PartCanvas.y(key));
        }
        return (int) Math.round(Math.max(0, Math.min(1, sink)) * (highest - lowest + 1));
    }

    /** A variant's blocks before they are anchored: the parts' canvas, the painted blocks and how far they sink. */
    private record BakedBlocks(PartCanvas canvas, Map<Long, NativeBlockState> painted, int sinkDepth) {
        Map<Vector3i, NativeBlockState> placed() {
            Map<Vector3i, NativeBlockState> placed = new HashMap<>();
            painted.forEach((key, state) -> placed.put(sunkPosition(key), state));
            return placed;
        }

        ProceduralBlocks.Anchor anchor() {
            List<Vector3i> cleared = canvas.cleared().stream().map(this::sunkPosition).toList();
            return ProceduralBlocks.Anchor.of(painted.isEmpty() ? cleared : placed().keySet()).over(cleared);
        }

        Vector3i sunkPosition(long key) {
            return new Vector3i(PartCanvas.x(key), PartCanvas.y(key) - sinkDepth, PartCanvas.z(key));
        }
    }
}
