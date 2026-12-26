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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the ground of a biome is made of, for a preview that draws its blocks from layers. */
final class UsualGround {
    private static final int WIDTH = 16;
    private static final int DEPTH = 32;
    /** The chunk of the column first, then those around it. */
    private static final int[][] CHUNKS = {{0, 0}, {-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, -1}, {-1, 1}, {1, 1}};

    private final BlockStates states;
    private final LandGenerator generator;

    UsualGround(BlockStates states, LandGenerator generator) {
        this.states = states;
        this.generator = generator;
    }

    /**
     * The fluid over a column, or an empty name, then the blocks from the ground down without hollows. At each depth it
     * is the block that most columns of this biome have, either of those on land or of those in a fluid. Columns at the
     * edge of the biome can have the ground of the next one. They count only where there are no others near.
     */
    List<String> at(int blockX, int blockZ) {
        LandChunk chunk = generator.chunk(blockX >> 4, blockZ >> 4);
        int biome = biome(chunk, blockX & 15, blockZ & 15);
        int over = over(chunk, blockX & 15, blockZ & 15);
        List<Map<Integer, Integer>> layers = List.of();
        for (int i = 0; i < CHUNKS.length && layers.isEmpty(); i++) {
            layers = layers(generator.chunk((blockX >> 4) + CHUNKS[i][0], (blockZ >> 4) + CHUNKS[i][1]), biome, states.isWet(over), true);
        }
        if (layers.isEmpty()) {
            layers = layers(generator.chunk(blockX >> 4, blockZ >> 4), biome, states.isWet(over), false);
        }
        List<String> names = new ArrayList<>();
        names.add(states.isWet(over) ? states.name(over) : "");
        for (Map<Integer, Integer> layer : layers) {
            names.add(states.name(layer.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                    .orElseThrow().getKey()));
        }
        return names;
    }

    private List<Map<Integer, Integer>> layers(LandChunk chunk, int biome, boolean wet, boolean inside) {
        List<Map<Integer, Integer>> layers = new ArrayList<>();
        for (int column = 0; column < WIDTH * WIDTH; column++) {
            int x = column / WIDTH;
            int z = column % WIDTH;
            if (biome(chunk, x, z) == biome && states.isWet(over(chunk, x, z)) == wet && (!inside || isInside(chunk, biome, x, z))) {
                count(chunk, x, z, layers);
            }
        }
        return layers;
    }

    /** Whether every cell that decides the biome of the ground block is of this biome. Those of other chunks are not known. */
    private static boolean isInside(LandChunk chunk, int biome, int x, int z) {
        if (x < 2 || z < 2 || x > 13 || z > 13) {
            return false;
        }
        int highest = (chunk.height() >> 2) - 1;
        int y = chunk.floor(x, z) - chunk.minY() - 2 >> 2;
        for (int corner = 0; corner < 8; corner++) {
            if (chunk.biome((x - 2 >> 2) + (corner >> 2), Math.clamp(y + (corner >> 1 & 1), 0, highest), (z - 2 >> 2) + (corner & 1)) != biome) {
                return false;
            }
        }
        return true;
    }

    private void count(LandChunk chunk, int x, int z, List<Map<Integer, Integer>> layers) {
        int depth = 0;
        for (int y = chunk.floor(x, z) - 1; y >= chunk.minY() && depth < DEPTH; y--) {
            int block = chunk.block(x, y, z);
            if (!states.blocksMotion(block)) {
                continue;
            }
            if (layers.size() == depth) {
                layers.add(new HashMap<>());
            }
            layers.get(depth++).merge(block, 1, Integer::sum);
        }
    }

    private static int over(LandChunk chunk, int x, int z) {
        return chunk.block(x, chunk.floor(x, z), z);
    }

    private static int biome(LandChunk chunk, int x, int z) {
        int ground = Math.max(chunk.floor(x, z) - 1, chunk.minY());
        return chunk.biome(x >> 2, ground - chunk.minY() >> 2, z >> 2);
    }
}
