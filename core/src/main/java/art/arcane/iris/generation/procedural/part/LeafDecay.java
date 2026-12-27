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

import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;

/**
 * Gives leaves the state vanilla decay expects: every leaf is told its distance to wood. Leaves farther from wood than
 * vanilla keeps are made persistent, so they stay; the pack's parts should keep wood near them instead.
 */
final class LeafDecay {
    private static final int UNREACHED_DISTANCE = ProceduralBlocks.UNREACHED_LEAF_DISTANCE;
    private static final int[][] NEIGHBORS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final Long2ObjectMap<NativeBlockState> blocks;
    private final ObjectBuilder builder;
    private final LongArrayList leaves = new LongArrayList();
    private final Reference2BooleanOpenHashMap<NativeBlockState> leafStates = new Reference2BooleanOpenHashMap<>();

    private LeafDecay(Long2ObjectMap<NativeBlockState> blocks, ObjectBuilder builder) {
        this.blocks = blocks;
        this.builder = builder;
        // Breadth first distances are independent of the order of the starting leaves.
        for (Long2ObjectMap.Entry<NativeBlockState> block : blocks.long2ObjectEntrySet()) {
            if (isLeaf(block.getValue())) {
                leaves.add(block.getLongKey());
            }
        }
    }

    /** Leaves that decay naturally, except those too far from wood, which are kept persistent. */
    static void supportLeaves(Long2ObjectMap<NativeBlockState> blocks, ObjectBuilder builder) {
        LeafDecay decay = new LeafDecay(blocks, builder);
        if (decay.leaves.isEmpty()) {
            return;
        }
        decay.markDistances();
    }

    /** Leaves that never decay. */
    static void persistLeaves(Long2ObjectMap<NativeBlockState> blocks, ObjectBuilder builder) {
        LeafDecay decay = new LeafDecay(blocks, builder);
        for (int index = 0; index < decay.leaves.size(); index++) {
            decay.setLeafState(decay.leaves.getLong(index), true, 1);
        }
    }

    private void markDistances() {
        Long2IntOpenHashMap distances = distances();
        for (int index = 0; index < leaves.size(); index++) {
            long leaf = leaves.getLong(index);
            int distance = distances.get(leaf);
            setLeafState(leaf, distance == UNREACHED_DISTANCE, distance);
        }
    }

    /** How many leaf steps each leaf is from wood, up to the farthest vanilla tracks. */
    private Long2IntOpenHashMap distances() {
        Long2IntOpenHashMap distances = new Long2IntOpenHashMap(leaves.size());
        distances.defaultReturnValue(UNREACHED_DISTANCE);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        for (int index = 0; index < leaves.size(); index++) {
            long leaf = leaves.getLong(index);
            for (int[] step : NEIGHBORS) {
                NativeBlockState neighbor = blocks.get(beside(leaf, step));
                if (neighbor != null && builder.isLog(neighbor)) {
                    distances.put(leaf, 1);
                    queue.enqueue(leaf);
                    break;
                }
            }
        }
        while (!queue.isEmpty()) {
            long leaf = queue.dequeueLong();
            int next = distances.get(leaf) + 1;
            if (next >= UNREACHED_DISTANCE) {
                continue;
            }
            for (int[] step : NEIGHBORS) {
                long beside = beside(leaf, step);
                NativeBlockState state = blocks.get(beside);
                if (state != null && isLeaf(state) && distances.get(beside) > next) {
                    distances.put(beside, next);
                    queue.enqueue(beside);
                }
            }
        }
        return distances;
    }

    private static long beside(long key, int[] step) {
        return PartCanvas.key(PartCanvas.x(key) + step[0], PartCanvas.y(key) + step[1], PartCanvas.z(key) + step[2]);
    }

    private void setLeafState(long leaf, boolean persistent, int distance) {
        NativeBlockState state = blocks.get(leaf);
        state = builder.withPropertyIfAccepted(state, "persistent", String.valueOf(persistent));
        blocks.put(leaf, builder.withPropertyIfAccepted(state, "distance", String.valueOf(distance)));
    }

    private boolean isLeaf(NativeBlockState state) {
        if (!leafStates.containsKey(state)) {
            leafStates.put(state, ProceduralBlocks.hasProperty(state, "persistent") && ProceduralBlocks.hasProperty(state, "distance"));
        }
        return leafStates.getBoolean(state);
    }
}
