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
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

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
    static final long DECORATION_SEED_SALT = 77777L;
    private static final long RULE_SEED_SALT = 4111L;
    static final long WEAR_SEED_SALT = 60013L;
    static final long SINK_SEED_SALT = 80021L;
    /** How much of the masonry of a wholly decayed drawing shows its age. */
    private static final double AGED = 0.6D;
    private static final int AGE_PATCH = 5;

    private ObjectBaker() {
    }

    static ProceduralShape bake(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        ProceduralObject definition = recipe.definition();
        BakedBlocks baked = bakeBlocks(recipe, objects, rng, blocks, profile);
        if (baked == null || baked.painted().isEmpty()) return null;
        Anchored anchor = baked.anchored();
        Map<IrisBlockVector, IrisBlockVector> attachments = new LinkedHashMap<>();
        for (Long2LongMap.Entry entry : baked.canvas().supports().long2LongEntrySet()) {
            attachments.put(anchor.position(entry.getLongKey()), anchor.position(entry.getLongValue()));
        }
        TreeGrounding grounding = null;
        if (definition.rootRole() != null) {
            List<TreeGrounding.Root> roots = new ArrayList<>();
            Set<TreeGrounding.Cell> canopy = new HashSet<>();
            for (Long2ObjectMap.Entry<NativeBlockState> entry : baked.painted().long2ObjectEntrySet()) {
                long key = entry.getLongKey();
                PartCanvas.Cell cell = baked.canvas().get(key);
                if (cell == null || baked.canvas().decoration(key) >= 0) continue;
                ProceduralBlock point = anchor.block(key, entry.getValue());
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
        return new ProceduralShape(anchor.width(), anchor.height(), anchor.depth(), anchor.blocks(baked.painted()), grounding, attachments,
                details(baked, anchor), tiles(baked, anchor), stands(baked, anchor));
    }

    /** The loose blocks of a variant; none when it has no blocks. */
    static LooseBlocks looseBlocks(VariantRecipe recipe, EmbeddedObjects.Drawn objects, RNG rng, ObjectBuilder blocks) {
        BakedBlocks baked = bakeBlocks(recipe, objects, rng, blocks, BakeProfile.NONE);
        if (baked == null) {
            return new LooseBlocks(List.of(), List.of(), List.of());
        }
        Map<Long, NativeBlockState> placed = new HashMap<>();
        baked.painted().forEach((key, state) -> placed.put(baked.sunkKey(key), state));
        Set<Long> excused = new HashSet<>();
        baked.canvas().supports().keySet().forEach(key -> excused.add(baked.sunkKey(key)));
        baked.canvas().floating().forEach(key -> excused.add(baked.sunkKey(key)));
        return LooseBlocks.in(placed, excused);
    }

    private static Map<IrisBlockVector, Integer> stands(BakedBlocks baked, Anchored anchor) {
        PartCanvas canvas = baked.canvas();
        Long2IntMap grown = canvas.stands().blocks(canvas);
        if (grown.isEmpty()) {
            return Map.of();
        }
        Map<IrisBlockVector, Integer> stands = new HashMap<>();
        for (LongIterator keys = baked.painted().keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            int stand = grown.get(canvas.get(key) == null ? canvas.supports().getOrDefault(key, key) : key);
            if (stand != 0) {
                stands.put(anchor.position(key), stand);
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
        Long2ObjectOpenHashMap<NativeBlockState> painted = new MaterialPainter(canvas, materials, blocks, seed, seed + RULE_SEED_SALT).paint();
        if (look.decay() > 0) {
            age(canvas, painted, look.decay(), blocks, seed + WEAR_SEED_SALT);
        }
        DetailPass.apply(canvas, painted, materials, blocks);
        if (look.decay() > 0 && !overgrowth.isEmpty()) {
            LongSet built = new LongOpenHashSet(painted.keySet());
            int lowest = canvas.cleared().isEmpty() ? 0 : ReachedBox.around(canvas.cleared()).minY();
            new Decorator(canvas, painted, blocks, seed, lowest, look).overgrow(overgrowth, look.decay(), seed + DECORATION_SEED_SALT, (key, state, used) -> true);
            painted.keySet().removeIf((long key) -> !built.contains(key) && !canvas.cleared().contains(key));
        }
        LeafDecay.persistLeaves(painted, blocks);
        BakedBlocks baked = new BakedBlocks(canvas, painted, 0);
        Anchored anchor = baked.anchored();
        return new ProceduralShape(anchor.width(), anchor.height(), anchor.depth(), anchor.blocks(painted), null, Map.of(), details(baked, anchor), Map.of(), Map.of());
    }

    /** Turns patches of masonry to its cracked and mossy relatives. */
    private static void age(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, double decay, ObjectBuilder blocks, long seed) {
        for (Long2ObjectMap.Entry<NativeBlockState> entry : painted.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            BuildBlock built = canvas.built(key);
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            if (built != null && built.block() == null && PartNoise.hash(x, y, z, seed) < decay * AGED) {
                entry.setValue(blocks.worn(entry.getValue(), PartNoise.patches(x, y, z, AGE_PATCH, seed) < 0.5D ? BlockForms.Weathering.CRACKED : BlockForms.Weathering.MOSSY));
            }
        }
    }

    /** The contents saved objects placed as parts brought along. */
    private static Map<IrisBlockVector, TileData> tiles(BakedBlocks baked, Anchored anchor) {
        Map<IrisBlockVector, TileData> tiles = new HashMap<>();
        for (Long2ObjectMap.Entry<TileData> tile : baked.canvas().tiles().long2ObjectEntrySet()) {
            if (baked.painted().containsKey(tile.getLongKey())) {
                tiles.put(anchor.position(tile.getLongKey()), tile.getValue());
            }
        }
        return tiles;
    }

    private static ObjectDetails details(BakedBlocks baked, Anchored anchor) {
        PartCanvas canvas = baked.canvas();
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        Long2ObjectMap<ObjectFixture> held = canvas.held();
        for (Long2ObjectMap.Entry<ObjectFixture> holding : held.long2ObjectEntrySet()) {
            long key = holding.getLongKey();
            ObjectFixture fixture = holding.getValue();
            NativeBlockState state = baked.painted().get(key);
            if (state == null) {
                continue;
            }
            fixtures.put(anchor.position(key), fixture);
            Long half = otherChestHalf(key, state, baked.painted());
            if (half != null && !fixture.loot().isEmpty() && !held.containsKey(half.longValue())) {
                fixtures.put(anchor.position(half), new ObjectFixture(fixture.loot(), null, null, List.of()));
            }
        }
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (LongIterator keys = canvas.cleared().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            if (!baked.painted().containsKey(key)) {
                cleared.add(anchor.position(key));
            }
        }
        List<ObjectAnchor> anchors = new ArrayList<>();
        for (PartCanvas.CanvasAnchor named : canvas.anchors()) {
            anchors.add(new ObjectAnchor(named.name(), anchor.position(named.key()), named.facing()));
        }
        boolean shaped = new ReferenceOpenHashSet<>(baked.painted().values()).stream().anyMatch(BlockForms::hasShape);
        return new ObjectDetails(anchor.origin(), fixtures, cleared, anchors, shaped);
    }

    /** The other half of a double chest. The game fills one of the two, so both have to know the loot. */
    private static Long otherChestHalf(long key, NativeBlockState state, Long2ObjectMap<NativeBlockState> painted) {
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

        Long2ObjectOpenHashMap<NativeBlockState> painted = new MaterialPainter(canvas, materials, blocks, definition.seed(),
                variantSeed + RULE_SEED_SALT).paint();
        if (EdgeJoiner.join(canvas, painted)) {
            painted = new MaterialPainter(canvas, materials, blocks, definition.seed(), variantSeed + RULE_SEED_SALT).paint();
        }
        if (painted.isEmpty()) return null;
        int sinkDepth = sinkDepth(ReachedBox.around(painted.keySet()).height(), definition.sink().sample(new RNG(variantSeed + SINK_SEED_SALT), 0));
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

    private static void waterlog(Long2ObjectMap<NativeBlockState> painted, ObjectBuilder blocks) {
        for (Long2ObjectMap.Entry<NativeBlockState> entry : painted.long2ObjectEntrySet()) {
            if ("false".equals(ProceduralBlocks.propertyValue(entry.getValue(), "waterlogged"))) {
                entry.setValue(blocks.withPropertyIfAccepted(entry.getValue(), "waterlogged", "true"));
            }
        }
    }

    /** How far the object sinks: a fraction of its height. Heights below it end up underground. */
    static int sinkDepth(int height, double sink) {
        return (int) Math.round(Math.max(0, Math.min(1, sink)) * height);
    }

    /** A variant's blocks before they are anchored: the parts' canvas, the painted blocks and how far they sink. */
    private record BakedBlocks(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, int sinkDepth) {
        /** Cleared positions widen the box, but only the blocks decide where it ends below and above. */
        Anchored anchored() {
            ReachedBox blocks = ReachedBox.around(painted.isEmpty() ? canvas.cleared() : painted.keySet());
            ReachedBox all = ReachedBox.around(canvas.cleared());
            all.add(blocks);
            return new Anchored(all.minX(), all.minZ(), all.width(), blocks.height(), all.depth(), sinkDepth);
        }

        long sunkKey(long key) {
            return PartCanvas.key(PartCanvas.x(key), PartCanvas.y(key) - sinkDepth, PartCanvas.z(key));
        }
    }

    /** Where canvas positions end up in the object: centered on x and z, its lowest layer one block above the anchor. */
    private record Anchored(int minX, int minZ, int width, int height, int depth, int sinkDepth) {
        ProceduralBlock block(long key, NativeBlockState state) {
            return new ProceduralBlock(PartCanvas.x(key) - minX - width / 2, PartCanvas.y(key) - sinkDepth - height / 2 + 1,
                    PartCanvas.z(key) - minZ - depth / 2, state);
        }

        IrisBlockVector position(long key) {
            ProceduralBlock block = block(key, null);
            return new IrisBlockVector(block.x(), block.y(), block.z());
        }

        /** Where the recipe started, which does not sink with its blocks. */
        IrisBlockVector origin() {
            return position(PartCanvas.key(0, sinkDepth, 0));
        }

        List<ProceduralBlock> blocks(Long2ObjectMap<NativeBlockState> painted) {
            List<ProceduralBlock> placed = new ArrayList<>(painted.size());
            for (Long2ObjectMap.Entry<NativeBlockState> entry : painted.long2ObjectEntrySet()) {
                placed.add(block(entry.getLongKey(), entry.getValue()));
            }
            return placed;
        }
    }
}
