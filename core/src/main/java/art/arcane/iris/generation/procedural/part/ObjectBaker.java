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

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.ArrayList;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.decoration.tree.TreeBlockCanvas;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.procedural.BakeProfile;
import art.arcane.iris.generation.procedural.ProceduralBlock;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralShape;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.HashMap;
import java.util.Map;

/** Bakes one variant of a procedural object: grows its parts, paints them, decorates them and settles the leaves. */
final class ObjectBaker {
    private static final long DECORATION_SEED_SALT = 77777L;
    private static final long RULE_SEED_SALT = 4111L;

    private ObjectBaker() {
    }

    static ProceduralShape bake(ProceduralObject definition, PartOutline outline, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        BakedBlocks baked = bakeBlocks(definition, outline, rng, blocks, profile);
        if (baked == null || baked.painted().isEmpty()) return null;
        var placed = baked.placed();
        ProceduralShape shape = ProceduralBlocks.assemble(placed);
        if (definition.rootRole() == null && baked.canvas().supports().isEmpty()) return shape;
        var anchor = ProceduralBlocks.Anchor.of(placed.keySet());
        var attachments = new LinkedHashMap<IrisBlockVector, IrisBlockVector>();
        baked.canvas().supports().forEach((key, support) -> attachments.put(
                position(anchor.place(baked.sunkPosition(key))), position(anchor.place(baked.sunkPosition(support)))));
        TreeGrounding grounding = null;
        if (definition.rootRole() != null) {
            var roots = new ArrayList<TreeGrounding.Root>();
            var canopy = new HashSet<TreeBlockCanvas.Vec>();
            for (var entry : baked.painted().entrySet()) {
                long key = entry.getKey();
                var cell = baked.canvas().get(key);
                if (cell == null || baked.canvas().decoration(key) >= 0) continue;
                var point = anchor.place(baked.sunkPosition(key));
                String role = baked.canvas().roleName(cell.role());
                if (definition.rootRole().equals(role) && PartCanvas.y(key) <= 0) {
                    roots.add(new TreeGrounding.Root(point.x(), point.y(), point.z(), entry.getValue()));
                } else if (role.equals(definition.canopyRole())) {
                    canopy.add(new TreeBlockCanvas.Vec(point.x(), point.y(), point.z()));
                }
            }
            if (roots.isEmpty()) throw new IllegalArgumentException("No root blocks at or below the base");
            grounding = TreeGrounding.create(roots, definition.rootExtension(), canopy);
        }
        return new ProceduralShape(shape.width(), shape.height(), shape.depth(), shape.blocks(), grounding, attachments);
    }

    private static IrisBlockVector position(ProceduralBlock block) {
        return new IrisBlockVector(block.x(), block.y(), block.z());
    }

    /** Bakes the variant {@code rng} draws, the same as {@link #bake}, and tells which part placed each of its blocks. */
    static PartTrace trace(ProceduralObject definition, PartOutline outline, RNG rng, ObjectBuilder blocks) {
        BakedBlocks baked = bakeBlocks(definition, outline, rng, blocks, BakeProfile.NONE);
        if (baked == null) {
            return PartTrace.EMPTY;
        }
        ProceduralBlocks.Anchor anchor = ProceduralBlocks.Anchor.of(baked.placed().keySet());
        Map<Long, Integer> partsByBlock = new HashMap<>();
        Map<Long, String> sources = new HashMap<>();
        PartCanvas canvas = baked.canvas();
        for (long key : baked.painted().keySet()) {
            ProceduralBlock position = anchor.place(baked.sunkPosition(key));
            long local = PartCanvas.key(position.x(), position.y(), position.z());
            if (canvas.decoration(key) >= 0) {
                sources.put(local, "decorations[" + canvas.decoration(key) + "]");
                continue;
            }
            PartCanvas.Cell cell = canvas.get(key);
            partsByBlock.put(local, cell.part());
            String rule = canvas.rule(key) < 0 ? "base" : "rules[" + canvas.rule(key) + "]";
            sources.put(local, outline.pathOf(cell.part()) + " · " + canvas.roleName(cell.role()) + " · " + rule);
        }
        return new PartTrace(partsByBlock, sources);
    }

    private static BakedBlocks bakeBlocks(ProceduralObject definition, PartOutline outline, RNG rng, ObjectBuilder blocks,
                                          BakeProfile profile) {
        PartCanvas canvas = new PartCanvas();
        long variantSeed = rng.nextLong();
        new PartGrower(canvas, definition.defaultRole(), outline).growRoots(definition.parts(), variantSeed);
        profile.lap(BakeProfile.Stage.PARTS);
        if (canvas.isEmpty()) {
            return null;
        }

        Map<Long, NativeBlockState> painted = new MaterialPainter(canvas, definition.materials(), blocks, definition.seed(),
                variantSeed + RULE_SEED_SALT).paint();
        if (painted.isEmpty()) return null;
        int sinkDepth = sinkDepth(painted, definition.sink());
        profile.lap(BakeProfile.Stage.PAINT);
        new Decorator(canvas, painted, blocks, definition.seed(), sinkDepth).decorate(definition.decorations(), variantSeed + DECORATION_SEED_SALT);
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

        Vector3i sunkPosition(long key) {
            return new Vector3i(PartCanvas.x(key), PartCanvas.y(key) - sinkDepth, PartCanvas.z(key));
        }
    }
}
