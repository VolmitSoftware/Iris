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

package art.arcane.iris.studio.bridge;

import art.arcane.iris.generation.mantle.MantleCarvingComponent;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.studio.scene.SceneBlocks;
import com.google.gson.Gson;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * The caves under one tile of the 3D world, carved the way the engine carves them but without generating a chunk: the
 * outside of the carved space, coloured by height. Tiles are laid out as the terrain's are: {@link #TILE_CELLS} cells
 * across, each a cube 2^level blocks wide, so a far tile costs the client as much to draw as a near one. A cell counts
 * as carved when at least a quarter of its blocks are, so tunnels thinner than a cell fade out with distance.
 * <p>
 * Each cell sent also names the faces the studio draws: those against rock and those on the tile's sides. A face
 * against carved space is never drawn, since only a camera inside the caves could see it.
 */
final class WorldCaveTile {
    static final int TILE_CELLS = 128;
    /** Cells of the coarsest level are a chunk wide, so no cell spans two chunks and chunks carve side by side. */
    static final int COARSEST_LEVEL = 4;
    private static final int CHUNK_BLOCKS = 16;
    private static final double CARVED_SHARE = 0.25;
    /** Surface heights are read this many blocks apart; the tallest is raised by a margin for the peaks between them. */
    private static final int SURFACE_SAMPLE_BLOCKS = 16;
    private static final int SURFACE_MARGIN_BLOCKS = 32;
    private static final int[][] NEIGHBOURS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    /** The colour of each band of heights from the highest down, as the studio's legend names them. */
    private static final HeightBand[] HEIGHT_BANDS = {
            new HeightBand(64, "minecraft:yellow_concrete"),
            new HeightBand(32, "minecraft:orange_concrete"),
            new HeightBand(0, "minecraft:red_concrete"),
            new HeightBand(-32, "minecraft:magenta_concrete"),
            new HeightBand(-64, "minecraft:purple_concrete"),
            new HeightBand(Integer.MIN_VALUE, "minecraft:blue_concrete")
    };

    private final int level;
    private final int cellBlocks;
    private final int originX;
    private final int originZ;
    private final int bottomY;
    private final int cellsHigh;
    private final int carvedBlocksPerCell;
    /** How many blocks of each cell are carved, up to a byte's worth. */
    private final byte[] carvedBlocks;

    WorldCaveTile(int tileX, int tileZ, int level, int bottomY, int cellsHigh) {
        this.level = level;
        this.cellBlocks = 1 << level;
        this.originX = tileX * TILE_CELLS * cellBlocks;
        this.originZ = tileZ * TILE_CELLS * cellBlocks;
        this.bottomY = bottomY;
        this.cellsHigh = cellsHigh;
        int cellVolume = cellBlocks * cellBlocks * cellBlocks;
        this.carvedBlocksPerCell = (int) Math.min(Byte.MAX_VALUE, Math.ceil(cellVolume * CARVED_SHARE));
        this.carvedBlocks = new byte[TILE_CELLS * TILE_CELLS * cellsHigh];
    }

    /** Caves open nothing above the surface, so the cells stop a little over the tallest ground of the tile. */
    private static int highestSurfaceY(Engine engine, int originX, int originZ, int cellBlocks) {
        int tileBlocks = TILE_CELLS * cellBlocks;
        double highest = 0;
        for (int x = 0; x <= tileBlocks; x += SURFACE_SAMPLE_BLOCKS) {
            for (int z = 0; z <= tileBlocks; z += SURFACE_SAMPLE_BLOCKS) {
                highest = Math.max(highest, engine.getComplex().getNaturalHeightStream().getDouble(originX + x, originZ + z));
            }
        }
        return (int) Math.ceil(highest);
    }

    /** The caves of the tile at {@code tileX}, {@code tileZ} of {@code level}; empty when the engine carves none. */
    static Outside of(Engine engine, int tileX, int tileZ, int level) {
        int cellBlocks = 1 << level;
        int surfaceY = highestSurfaceY(engine, tileX * TILE_CELLS * cellBlocks, tileZ * TILE_CELLS * cellBlocks, cellBlocks);
        int highestCarvableY = Math.min(engine.getHeight(), surfaceY + SURFACE_MARGIN_BLOCKS);
        WorldCaveTile tile = new WorldCaveTile(tileX, tileZ, level, engine.getMinHeight(), Math.ceilDiv(highestCarvableY, cellBlocks));
        MantleCarvingComponent carving = carvingOf(engine);
        if (carving != null) {
            tile.carve(carving);
        }
        return tile.outside();
    }

    private static MantleCarvingComponent carvingOf(Engine engine) {
        return engine.getMantle().getRegisteredComponents().values().stream()
                .filter(MantleCarvingComponent.class::isInstance)
                .map(MantleCarvingComponent.class::cast)
                .findFirst()
                .orElse(null);
    }

    private void carve(MantleCarvingComponent carving) {
        int chunksAcross = TILE_CELLS * cellBlocks / CHUNK_BLOCKS;
        int firstChunkX = Math.floorDiv(originX, CHUNK_BLOCKS);
        int firstChunkZ = Math.floorDiv(originZ, CHUNK_BLOCKS);
        IntStream.range(0, chunksAcross * chunksAcross).parallel().forEach(chunk -> {
            int chunkX = firstChunkX + (chunk / chunksAcross);
            int chunkZ = firstChunkZ + (chunk % chunksAcross);
            int fromX = (chunkX * CHUNK_BLOCKS) - originX;
            int fromZ = (chunkZ * CHUNK_BLOCKS) - originZ;
            carving.previewChunk(chunkX, chunkZ, (localX, y, localZ) -> mark(fromX + localX, y, fromZ + localZ));
        });
    }

    /** Counts one carved block, {@code y} from the dimension's bottom and x and z from the tile's corner. */
    void mark(int blockX, int y, int blockZ) {
        int cellY = y >> level;
        if (cellY >= cellsHigh) {
            return;
        }
        int cell = cellOf(blockX >> level, cellY, blockZ >> level);
        if (carvedBlocks[cell] < Byte.MAX_VALUE) {
            carvedBlocks[cell]++;
        }
    }

    private boolean isCarved(int x, int y, int z) {
        return carvedBlocks[cellOf(x, y, z)] >= carvedBlocksPerCell;
    }

    // Only carved cells that touch rock are kept, as the inside of a cave could not be seen. The tile's sides are not
    // rock: the caves go on into the next tile.
    Outside outside() {
        SceneBlocks scene = new SceneBlocks();
        ByteArrayOutputStream drawnFaces = new ByteArrayOutputStream();
        for (int y = 0; y < cellsHigh; y++) {
            String band = bandAt(bottomY + (y * cellBlocks));
            for (int z = 0; z < TILE_CELLS; z++) {
                for (int x = 0; x < TILE_CELLS; x++) {
                    int rockFaces = isCarved(x, y, z) ? rockFaces(x, y, z) : 0;
                    if (rockFaces == 0) {
                        continue;
                    }
                    scene.add(x, y, z, band);
                    drawnFaces.write(rockFaces | sideFaces(x, z));
                }
            }
        }
        return new Outside(scene, drawnFaces.toByteArray());
    }

    /** The faces of a cell that border rock within the tile, below the dimension or above the carvable heights. */
    private int rockFaces(int x, int y, int z) {
        int faces = 0;
        for (int face = 0; face < NEIGHBOURS.length; face++) {
            int[] step = NEIGHBOURS[face];
            int nx = x + step[0];
            int ny = y + step[1];
            int nz = z + step[2];
            if (besideTile(nx, nz)) {
                continue;
            }
            if (ny < 0 || ny >= cellsHigh || !isCarved(nx, ny, nz)) {
                faces |= 1 << face;
            }
        }
        return faces;
    }

    /** The faces of a cell on the tile's sides, drawn as before as the edge of what this tile shows. */
    private static int sideFaces(int x, int z) {
        int faces = 0;
        for (int face = 0; face < NEIGHBOURS.length; face++) {
            if (besideTile(x + NEIGHBOURS[face][0], z + NEIGHBOURS[face][2])) {
                faces |= 1 << face;
            }
        }
        return faces;
    }

    private static boolean besideTile(int x, int z) {
        return x < 0 || z < 0 || x >= TILE_CELLS || z >= TILE_CELLS;
    }

    private int cellOf(int x, int y, int z) {
        return (y * TILE_CELLS + z) * TILE_CELLS + x;
    }

    private static String bandAt(int worldY) {
        for (HeightBand band : HEIGHT_BANDS) {
            if (worldY >= band.lowestY()) {
                return band.block();
            }
        }
        return HEIGHT_BANDS[HEIGHT_BANDS.length - 1].block();
    }

    private record HeightBand(int lowestY, String block) {
    }

    /**
     * A tile's outside cells, encoded as {@link SceneBlocks} encodes them and followed by one byte per cell in the same
     * order: bit i is set when the cell's face toward {@code NEIGHBOURS[i]} (+x, -x, +y, -y, +z, -z) is drawn.
     */
    record Outside(SceneBlocks cells, byte[] drawnFaces) {
        byte[] encode(Gson gson) {
            byte[] scene = cells.encode(gson);
            byte[] encoded = Arrays.copyOf(scene, scene.length + drawnFaces.length);
            System.arraycopy(drawnFaces, 0, encoded, scene.length, drawnFaces.length);
            return encoded;
        }
    }
}
