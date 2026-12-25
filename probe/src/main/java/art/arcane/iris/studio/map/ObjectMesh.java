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


package art.arcane.iris.studio.map;

import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.studio.map.BlockModel.Face;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The faces of an object's blocks that can be seen from outside. A face is left out when the neighbour on its side
 * covers that side, which is most of them in a large object. See-through faces, like water and stained glass, are
 * kept apart because they are drawn last, blended over everything behind them.
 */
record ObjectMesh(List<Quad> solidQuads, List<Quad> translucentQuads, Bounds bounds) {
    static ObjectMesh build(Map<IrisBlockVector, NativeBlockState> blocks, Function<NativeBlockState, BlockModel> modelOf) {
        Bounds bounds = Bounds.of(blocks.keySet());
        List<Quad> solid = new ArrayList<>();
        List<Quad> translucent = new ArrayList<>();
        BlockGrid grid = new BlockGrid(blocks, modelOf, bounds);
        for (IrisBlockVector position : blocks.keySet()) {
            int x = position.getBlockX();
            int y = position.getBlockY();
            int z = position.getBlockZ();
            int cell = grid.cellAt(x, y, z);
            for (Face face : grid.modelIn(cell).faces()) {
                if (!grid.isHiddenByNeighbour(x, y, z, face)) {
                    (face.texture().isTranslucent() ? translucent : solid).add(new Quad(face, x, y, z));
                }
            }
        }
        return new ObjectMesh(List.copyOf(solid), List.copyOf(translucent), bounds);
    }

    /**
     * The object's blocks laid out in an array over its bounds, so finding a block's neighbours is quick. Looking them
     * up by {@link BlockVector} in a map is slow, since its hash codes collide a lot.
     */
    private static final class BlockGrid {
        private final Bounds bounds;
        private final NativeBlockState[] blocks;
        private final BlockModel[] models;

        BlockGrid(Map<IrisBlockVector, NativeBlockState> placed, Function<NativeBlockState, BlockModel> modelOf, Bounds bounds) {
            this.bounds = bounds;
            int cells = bounds.sizeX() * bounds.sizeY() * bounds.sizeZ();
            this.blocks = new NativeBlockState[cells];
            this.models = new BlockModel[cells];
            placed.forEach((position, block) -> {
                int cell = cellAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
                blocks[cell] = block;
                models[cell] = modelOf.apply(block);
            });
        }

        int cellAt(int x, int y, int z) {
            return ((y - bounds.minY()) * bounds.sizeZ() + (z - bounds.minZ())) * bounds.sizeX() + (x - bounds.minX());
        }

        BlockModel modelIn(int cell) {
            return models[cell];
        }

        // Glass next to glass and water next to water hide the side between them too, as they do in the game.
        boolean isHiddenByNeighbour(int x, int y, int z, Face face) {
            CubeFace side = face.cullFace();
            if (side == null || !contains(x + side.stepX(), y + side.stepY(), z + side.stepZ())) {
                return false;
            }
            int cell = cellAt(x, y, z);
            int neighbourCell = cellAt(x + side.stepX(), y + side.stepY(), z + side.stepZ());
            NativeBlockState neighbour = blocks[neighbourCell];
            if (neighbour == null) {
                return false;
            }
            BlockModel neighbourModel = models[neighbourCell];
            if (neighbourModel.coveredSides().contains(side.opposite())) {
                return true;
            }
            return isSameBlockType(neighbour, blocks[cell]) && models[cell].hidesSameBlockSides()
                    && neighbourModel.hidesSameBlockSides();
        }

        private static boolean isSameBlockType(NativeBlockState first, NativeBlockState second) {
            return IrisProceduralBlocks.materialKey(first).equals(IrisProceduralBlocks.materialKey(second));
        }

        private boolean contains(int x, int y, int z) {
            return x >= bounds.minX() && x < bounds.maxX() && y >= bounds.minY() && y < bounds.maxY()
                    && z >= bounds.minZ() && z < bounds.maxZ();
        }
    }

    /**
     * A model face placed at a block in the object.
     */
    record Quad(Face face, int x, int y, int z) {
        double originX() {
            return x + face.origin().x();
        }

        double originY() {
            return y + face.origin().y();
        }

        double originZ() {
            return z + face.origin().z();
        }
    }

    /**
     * The blocks' extent, with the maximum one past the last block so a single block spans one unit.
     */
    record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        private static final Bounds EMPTY = new Bounds(0, 0, 0, 1, 1, 1);

        static Bounds of(Iterable<IrisBlockVector> positions) {
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (IrisBlockVector position : positions) {
                minX = Math.min(minX, position.getBlockX());
                minY = Math.min(minY, position.getBlockY());
                minZ = Math.min(minZ, position.getBlockZ());
                maxX = Math.max(maxX, position.getBlockX() + 1);
                maxY = Math.max(maxY, position.getBlockY() + 1);
                maxZ = Math.max(maxZ, position.getBlockZ() + 1);
            }
            return minX == Integer.MAX_VALUE ? EMPTY : new Bounds(minX, minY, minZ, maxX, maxY, maxZ);
        }

        int sizeX() {
            return maxX - minX;
        }

        int sizeY() {
            return maxY - minY;
        }

        int sizeZ() {
            return maxZ - minZ;
        }

        int largestSize() {
            return Math.max(sizeX(), Math.max(sizeY(), sizeZ()));
        }
    }
}
