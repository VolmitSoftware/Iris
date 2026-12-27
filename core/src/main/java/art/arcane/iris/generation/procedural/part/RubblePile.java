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
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.MaterialForms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Heaps fallen blocks where they came down: inside, against the foot of the walls and in open cellars. The heaps stay
 * inside the box the object had when it was whole.
 */
final class RubblePile {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** How far from where it stood a block may land. */
    private static final int SPREAD = 2;
    /** The tallest heap, in half blocks. */
    static final int HIGHEST = 6;
    /** Fallen blocks over one block of floor that make the tallest heap. */
    private static final double FULL_HEAP = 5;
    /** The share of the ground heaps leave open. */
    private static final double BARE_GROUND = 0.3;
    /** Heaps lie on floors and on walls this low, not on top of walls that still stand. */
    private static final int LOW_WALL = 2;
    private static final int NOWHERE = Integer.MIN_VALUE;

    /** @param forms the cut blocks its material names; null when it names none */
    record Fallen(long key, PartCanvas.Cell cell, NativeBlockState state, MaterialForms forms) {
    }

    private final PartCanvas canvas;
    private final Long2ObjectMap<NativeBlockState> painted;
    private final ObjectBuilder blocks;
    private final int groundY;
    private final long seed;
    private final int minX;
    private final int minZ;
    private final int width;
    private final int depth;

    /** @param painted the object before it wore, whose box the rubble stays in */
    RubblePile(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted, ObjectBuilder blocks, int groundY, long seed) {
        this.canvas = canvas;
        this.painted = painted;
        this.blocks = blocks;
        this.groundY = groundY;
        this.seed = seed;
        ReachedBox box = ReachedBox.around(painted.keySet());
        this.minX = box.minX();
        this.minZ = box.minZ();
        this.width = box.width();
        this.depth = box.depth();
    }

    /**
     * @param share how much of what fell still lies there, from 0 to 1
     * @param decay past the point where walls are low, rubble is carried off and grown over too
     * @param keptOpen positions no heap may start at; the heaps beside them stay low enough to climb
     */
    void pile(Collection<Fallen> fallen, double share, double decay, LongSet keptOpen) {
        List<Fallen> stones = fallen.stream().filter(block -> BlockForms.fillsBlock(block.state()) && block.cell() != null
                && !BlockForms.nameOf(block.state()).endsWith("glass")).toList();
        if (share <= 0 || stones.isEmpty()) {
            return;
        }
        double[][] mass = new double[width][depth];
        List<List<Fallen>> near = new ArrayList<>();
        for (int index = 0; index < width * depth; index++) {
            near.add(new ArrayList<>());
        }
        double part = 1D / ((2 * SPREAD + 1) * (2 * SPREAD + 1));
        for (Fallen stone : stones) {
            int column = PartCanvas.x(stone.key()) - minX;
            int row = PartCanvas.z(stone.key()) - minZ;
            for (int x = Math.max(0, column - SPREAD); x <= Math.min(width - 1, column + SPREAD); x++) {
                for (int z = Math.max(0, row - SPREAD); z <= Math.min(depth - 1, row + SPREAD); z++) {
                    mass[x][z] += part;
                    near.get(x * depth + z).add(stone);
                }
            }
        }
        int[][] halves = new int[width][depth];
        int[][] feet = new int[width][depth];
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                double patch = Math.max(0, PartNoise.patches(x + minX, 0, z + minZ, 3.5, seed) - BARE_GROUND) / (1 - BARE_GROUND);
                double left = Math.min(1, share * 2.5) * (1 - 1.5 * Math.max(0, decay - 0.6));
                feet[x][z] = foot(x + minX, z + minZ);
                boolean open = keptOpen.contains(PartCanvas.key(x + minX, feet[x][z], z + minZ));
                halves[x][z] = open ? 0 : (int) Math.round(HIGHEST * left * Math.min(1, mass[x][z] / FULL_HEAP) * patch);
            }
        }
        level(halves);
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (halves[x][z] > 0 && feet[x][z] != NOWHERE) {
                    heap(x + minX, feet[x][z], z + minZ, halves[x][z], near.get(x * depth + z));
                }
            }
        }
    }

    /** Lets heaps slide until no side is steeper than one block. */
    private static void level(int[][] halves) {
        for (int pass = 0; pass < HIGHEST; pass++) {
            for (int x = 0; x < halves.length; x++) {
                for (int z = 0; z < halves[x].length; z++) {
                    int lowest = HIGHEST;
                    lowest = Math.min(lowest, x > 0 ? halves[x - 1][z] : 0);
                    lowest = Math.min(lowest, x < halves.length - 1 ? halves[x + 1][z] : 0);
                    lowest = Math.min(lowest, z > 0 ? halves[x][z - 1] : 0);
                    lowest = Math.min(lowest, z < halves[x].length - 1 ? halves[x][z + 1] : 0);
                    halves[x][z] = Math.min(halves[x][z], lowest + 2);
                }
            }
        }
    }

    /** The height a heap starts at in the column, down in the cellar where the floor over it is gone. */
    private int foot(int x, int z) {
        int y = groundY;
        while (painted.containsKey(PartCanvas.key(x, y, z))) {
            y++;
        }
        while (y <= groundY && canvas.cleared().contains(PartCanvas.key(x, y - 1, z)) && !painted.containsKey(PartCanvas.key(x, y - 1, z))) {
            y--;
        }
        NativeBlockState below = painted.get(PartCanvas.key(x, y - 1, z));
        return y - groundY > LOW_WALL || below != null && !BlockForms.fillsBlock(below) ? NOWHERE : y;
    }

    private void heap(int x, int y, int z, int halves, List<Fallen> stones) {
        int highest = stones.stream().mapToInt(stone -> PartCanvas.y(stone.key())).max().orElse(groundY);
        for (int height = 0; height < halves; height += 2) {
            long key = PartCanvas.key(x, y + height / 2, z);
            if (painted.containsKey(key) || y + height / 2 > highest) {
                return;
            }
            Fallen stone = stones.get((int) (PartNoise.hash(x, y + height, z, seed + 5) * stones.size()));
            place(key, stone, height + 1 < halves);
        }
    }

    private void place(long key, Fallen stone, boolean whole) {
        int x = PartCanvas.x(key);
        int y = PartCanvas.y(key);
        int z = PartCanvas.z(key);
        double roll = PartNoise.hash(x, y, z, seed + 7);
        BlockFace side = SIDES[(int) (PartNoise.hash(x, y, z, seed + 9) * SIDES.length)];
        BlockShape shape = whole ? BlockShape.facing(BlockForm.FULL, side)
                : roll < 0.35 ? BlockShape.facing(BlockForm.STAIRS, side) : BlockShape.of(BlockForm.SLAB);
        BlockForms.Weathering weathering = roll < 0.4 ? BlockForms.Weathering.COBBLED : roll < 0.7 ? BlockForms.Weathering.MOSSY : BlockForms.Weathering.CRACKED;
        NativeBlockState state = blocks.worn(BlockForms.shaped(blocks, blocks.worn(stone.state(), weathering), shape, stone.forms()), weathering);
        if (!whole && BlockForms.fillsBlock(state)) {
            return;
        }
        canvas.place(x, y, z, PartMode.ADD, stone.cell());
        canvas.build(key, new BuildBlock(null, null, shape, null, null));
        painted.put(key, state);
    }
}
