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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finishes painted blocks by their neighbours: rounds stepped edges and connects fences, walls, panes and stairs the way
 * the game does when a player places them. Placing an object updates no neighbours, so the states have to be right here.
 */
final class DetailPass {
    /** Whole blocks the game leaves apart from fences, walls and panes. */
    private static final Set<String> UNJOINED = Set.of("minecraft:melon", "minecraft:pumpkin", "minecraft:carved_pumpkin", "minecraft:jack_o_lantern");
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final PartCanvas canvas;
    private final Long2ObjectMap<NativeBlockState> painted;
    private final ObjectBuilder blocks;

    private DetailPass(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, ObjectBuilder blocks) {
        this.canvas = canvas;
        this.painted = painted;
        this.blocks = blocks;
    }

    static void apply(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, List<ProceduralMaterial> materials, ObjectBuilder blocks) {
        DetailPass pass = new DetailPass(canvas, painted, blocks);
        pass.join(pass.roundEdges(materials));
    }

    /** Swaps the edge blocks of smooth materials for stairs and slabs; returns the positions it changed. */
    private LongSet roundEdges(List<ProceduralMaterial> materials) {
        Map<Integer, ProceduralMaterial> smooth = new HashMap<>();
        for (ProceduralMaterial material : materials) {
            if (material.smooth()) {
                smooth.putIfAbsent(canvas.role(material.role()), material);
            }
        }
        if (smooth.isEmpty()) {
            return LongSets.EMPTY_SET;
        }
        Long2ObjectOpenHashMap<NativeBlockState> rounded = new Long2ObjectOpenHashMap<>();
        for (Long2ObjectMap.Entry<NativeBlockState> entry : painted.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            PartCanvas.Cell cell = canvas.get(key);
            ProceduralMaterial material = cell == null || canvas.built(key) != null ? null : smooth.get(cell.role());
            if (material == null || PartCanvas.y(key) < 0 || !BlockForms.fillsBlock(entry.getValue())) {
                continue;
            }
            BlockShape shape = roundedShape(key);
            if (shape != null) {
                NativeBlockState state = BlockForms.shaped(blocks, entry.getValue(), shape, material.forms());
                if (!BlockForms.nameOf(state).equals(BlockForms.nameOf(entry.getValue()))) {
                    rounded.put(key, state);
                }
            }
        }
        painted.putAll(rounded);
        return rounded.keySet();
    }

    /** The cut that rounds an edge open above or below; null when the block is not one. */
    private BlockShape roundedShape(long key) {
        boolean openAbove = !painted.containsKey(beside(key, BlockFace.UP));
        boolean openBelow = PartCanvas.y(key) > 0 && !painted.containsKey(beside(key, BlockFace.DOWN));
        if (openAbove == openBelow) {
            return null;
        }
        List<BlockFace> open = new ArrayList<>();
        for (BlockFace side : SIDES) {
            if (!painted.containsKey(beside(key, side))) {
                open.add(side);
            }
        }
        BlockShape shape;
        if (open.size() == 1) {
            shape = BlockShape.facing(BlockForm.STAIRS, open.getFirst().opposite());
        } else if (open.size() == 2 && open.get(0) != open.get(1).opposite()) {
            BlockFace facing = open.get(0).opposite();
            boolean left = open.get(1).opposite() == facing.turned(3);
            shape = BlockShape.facing(BlockForm.STAIRS, facing).with("shape", left ? "outer_left" : "outer_right");
        } else if (open.size() >= 2) {
            shape = BlockShape.of(BlockForm.SLAB);
        } else {
            return null;
        }
        return openBelow ? shape.onUpperHalf() : shape;
    }

    /** Joins the built blocks and the blocks cut for round edges; a built block is never cut. */
    private void join(LongSet cut) {
        LongArrayList order = new LongArrayList();
        addJoining(canvas.built().keySet(), order);
        addJoining(cut, order);
        // A wall post's height follows the block above it.
        order.unstableSort((one, other) -> PartCanvas.y(one) == PartCanvas.y(other) ? Long.compare(one, other) : Integer.compare(PartCanvas.y(other), PartCanvas.y(one)));
        for (int index = 0; index < order.size(); index++) {
            long key = order.getLong(index);
            NativeBlockState state = painted.get(key);
            String name = BlockForms.nameOf(state);
            if (name.endsWith("_stairs")) {
                painted.put(key, joinedStairs(key, state));
            } else if (name.endsWith("_wall") && ProceduralBlocks.hasProperty(state, "up")) {
                painted.put(key, joinedWall(key, state));
            } else if (name.endsWith("_fence") || isPane(state)) {
                painted.put(key, joinedToSides(key, state));
            } else if (name.endsWith("_fence_gate")) {
                painted.put(key, joinedGate(key, state));
            }
        }
    }

    private void addJoining(LongSet keys, LongArrayList order) {
        for (LongIterator all = keys.iterator(); all.hasNext(); ) {
            long key = all.nextLong();
            NativeBlockState state = painted.get(key);
            if (state != null && isJoining(state)) {
                order.add(key);
            }
        }
    }

    private static boolean isJoining(NativeBlockState state) {
        String name = BlockForms.nameOf(state);
        return name.endsWith("_stairs") || name.endsWith("_wall") || name.endsWith("_fence") || name.endsWith("_fence_gate") || isPane(state);
    }

    private NativeBlockState joinedToSides(long key, NativeBlockState state) {
        NativeBlockState joined = state;
        for (BlockFace side : SIDES) {
            boolean reaches = joins(state, painted.get(beside(key, side)), side) || isPane(state) && isArch(beside(key, side), side);
            joined = blocks.withPropertyIfAccepted(joined, side.key(), Boolean.toString(reaches));
        }
        return joined;
    }

    /** Whether the block on {@code side} of a pane is stairs on the edge of a window, whose tall half is away from the glass. */
    private boolean isArch(long key, BlockFace side) {
        BuildBlock built = canvas.built(key);
        return built != null && "straight".equals(built.shape().properties().get("shape")) && isStairs(painted.get(key)) && facing(painted.get(key)) == side;
    }

    private NativeBlockState joinedWall(long key, NativeBlockState state) {
        NativeBlockState above = painted.get(beside(key, BlockFace.UP));
        NativeBlockState joined = state;
        boolean[] open = new boolean[SIDES.length];
        boolean[] tall = new boolean[SIDES.length];
        for (int index = 0; index < SIDES.length; index++) {
            BlockFace side = SIDES[index];
            open[index] = !joins(state, painted.get(beside(key, side)), side);
            tall[index] = !open[index] && above != null && (coversBelow(above) || isWall(above) && !"none".equals(ProceduralBlocks.propertyValue(above, side.key())));
            joined = blocks.withPropertyIfAccepted(joined, side.key(), open[index] ? "none" : tall[index] ? "tall" : "low");
        }
        boolean straight = !(open[0] && open[1] && open[2] && open[3]) && open[0] == open[2] && open[1] == open[3];
        boolean covered = above != null && (isWall(above) ? "true".equals(ProceduralBlocks.propertyValue(above, "up"))
                : !(tall[0] && tall[2] || tall[1] && tall[3]));
        return blocks.withPropertyIfAccepted(joined, "up", Boolean.toString(!straight || covered));
    }

    private NativeBlockState joinedGate(long key, NativeBlockState state) {
        BlockFace facing = facing(state);
        if (facing == null) {
            return state;
        }
        boolean inWall = isWall(painted.get(beside(key, facing.turned(1)))) || isWall(painted.get(beside(key, facing.turned(3))));
        return blocks.withPropertyIfAccepted(state, "in_wall", Boolean.toString(inWall));
    }

    private NativeBlockState joinedStairs(long key, NativeBlockState state) {
        BuildBlock built = canvas.built(key);
        if (built == null || built.shape().properties().containsKey("shape")) {
            return state;
        }
        return blocks.withPropertyIfAccepted(state, "shape", stairShape(key, state));
    }

    private String stairShape(long key, NativeBlockState state) {
        BlockFace facing = facing(state);
        if (facing == null) {
            return "straight";
        }
        BlockFace front = sideways(state, painted.get(beside(key, facing)), facing);
        if (front != null && !continues(state, painted.get(beside(key, front.opposite())))) {
            return front == facing.turned(3) ? "outer_left" : "outer_right";
        }
        BlockFace back = sideways(state, painted.get(beside(key, facing.opposite())), facing);
        if (back != null && !continues(state, painted.get(beside(key, back)))) {
            return back == facing.turned(3) ? "inner_left" : "inner_right";
        }
        return "straight";
    }

    /** The side the other stairs face when they are on the same half and cross these; null otherwise. */
    private static BlockFace sideways(NativeBlockState stairs, NativeBlockState other, BlockFace facing) {
        if (!isStairs(other) || !sameHalf(stairs, other)) {
            return null;
        }
        BlockFace otherFacing = facing(other);
        return otherFacing == null || otherFacing == facing || otherFacing == facing.opposite() ? null : otherFacing;
    }

    private static boolean continues(NativeBlockState stairs, NativeBlockState other) {
        return isStairs(other) && sameHalf(stairs, other) && facing(other) == facing(stairs);
    }

    /** Whether a fence, wall or pane joins the block on {@code side} of it. */
    private static boolean joins(NativeBlockState state, NativeBlockState other, BlockFace side) {
        if (other == null) {
            return false;
        }
        boolean fence = BlockForms.nameOf(state).endsWith("_fence");
        String otherName = BlockForms.nameOf(other);
        if (otherName.endsWith("_fence")) {
            return fence && isNetherBrick(state) == isNetherBrick(other);
        }
        if (otherName.endsWith("_fence_gate")) {
            BlockFace facing = facing(other);
            return !isPane(state) && facing != null && facing != side && facing != side.opposite();
        }
        if (isWall(other) || isPane(other)) {
            return !fence;
        }
        return BlockForms.fillsBlock(other) && !UNJOINED.contains(otherName) || isStairs(other) && facing(other) == side.opposite();
    }

    private static boolean coversBelow(NativeBlockState above) {
        return BlockForms.fillsBlock(above) || isStairs(above) && "bottom".equals(ProceduralBlocks.propertyValue(above, "half"))
                || "bottom".equals(ProceduralBlocks.propertyValue(above, "type"));
    }

    private static boolean sameHalf(NativeBlockState one, NativeBlockState other) {
        String half = ProceduralBlocks.propertyValue(one, "half");
        return half != null && half.equals(ProceduralBlocks.propertyValue(other, "half"));
    }

    private static boolean isNetherBrick(NativeBlockState state) {
        return BlockForms.nameOf(state).endsWith("nether_brick_fence");
    }

    private static boolean isStairs(NativeBlockState state) {
        return state != null && BlockForms.nameOf(state).endsWith("_stairs");
    }

    private static boolean isWall(NativeBlockState state) {
        return state != null && BlockForms.nameOf(state).endsWith("_wall") && ProceduralBlocks.hasProperty(state, "up");
    }

    private static boolean isPane(NativeBlockState state) {
        String name = BlockForms.nameOf(state);
        return name.endsWith("_pane") || name.endsWith("_bars");
    }

    private static BlockFace facing(NativeBlockState state) {
        String facing = ProceduralBlocks.propertyValue(state, "facing");
        for (BlockFace side : SIDES) {
            if (side.key().equals(facing)) {
                return side;
            }
        }
        return null;
    }

    private static long beside(long key, BlockFace face) {
        return PartCanvas.key(PartCanvas.x(key) + face.stepX(), PartCanvas.y(key) + face.stepY(), PartCanvas.z(key) + face.stepZ());
    }
}
