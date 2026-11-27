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

import art.arcane.iris.studio.map.blocks.TileBlocks;
import com.google.gson.Gson;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * A square of the map as the Iris Studio app reads it, little endian:
 * <pre>
 * u32 header length | header, UTF-8 JSON | padding to 4 bytes
 * i16 subjects[grid²] | padding to 4 | i16 regions[grid²] | padding to 4 | f32 heights[grid²], when the header says so
 * i16 ground[grid²] | padding to 4 | i16 cover[grid²] | padding to 4 | i16 raisedCounts[grid²] | padding to 4
 * | i16 raisedY[raised] | padding to 4 | i16 raised[raised] | padding to 4, when the header names blocks
 * u8 voxelX[voxels] | padding to 4 | u8 voxelZ[voxels] | padding to 4 | i16 voxelY[voxels] | padding to 4
 * | i16 voxelBlock[voxels] | padding to 4 | u8 voxelFaces[voxels] | padding to 4 | u8 voxelLights[voxels] | padding to 4
 * | u16 voxelShades[shades] | padding to 4, when the header counts voxels
 * i16 runCounts[grid²] | padding to 4 | i16 runBottoms[runs] | padding to 4 | i16 runTops[runs] | padding to 4
 * | i16 runBlocks[runs] | padding to 4 | i16 runCovers[runs] | padding to 4 | u8 runCoverShares[runs] | padding to 4
 * | u8 runLights[runs] | padding to 4 | u8 runOcclusions[runs] | padding to 4, when the header counts runs
 * </pre>
 * The grids hold {@code (size + 2)²} cells row by row: the tile's pixels inside a ring of the neighbouring tiles' edge
 * pixels, so edges and slopes continue across tiles. Subjects and regions index the header's labels; the block grids
 * index the header's blocks. The header also counts the raised blocks, the blocks seen from the open air and the runs,
 * the last two -1 on a tile without them; {@code shades} is the count of faces the voxel faces name, one a set bit.
 *
 * @param subjectKind BIOME, REGION or WATER: what the subjects are
 * @param heights     null when the tile carries none
 * @param blocks      the tops of the tile's columns, or null when none were asked for
 */
record StudioTile(int size, double blocksPerPixel, String subjectKind, List<Label> labels, short[] subjects, short[] regions,
                  float[] heights, TileBlocks blocks) {
    static final short NO_LABEL = -1;
    private static final int ALIGNMENT_BYTES = 4;
    private static final int NONE = -1;

    StudioTile(int size, double blocksPerPixel, String subjectKind, List<Label> labels, short[] subjects, short[] regions, float[] heights) {
        this(size, blocksPerPixel, subjectKind, labels, subjects, regions, heights, null);
    }

    /** This tile with {@code blocks} on top of its columns, and their ground's heights where it carries heights. */
    StudioTile withBlocks(TileBlocks blocks, float[] groundHeights) {
        return new StudioTile(size, blocksPerPixel, subjectKind, labels, subjects, regions, heights == null ? null : groundHeights, blocks);
    }

    /** @param color 0xRRGGBB */
    record Label(String kind, String key, String name, int color) {
    }

    byte[] encode(Gson gson) {
        int raised = blocks == null ? 0 : blocks.raised().length;
        TileBlocks.Voxels voxels = blocks == null ? null : blocks.voxels();
        TileBlocks.Runs runs = blocks == null ? null : blocks.runs();
        int voxelCount = voxels == null ? NONE : voxels.count();
        int runCount = runs == null ? NONE : runs.count();
        byte[] header = gson.toJson(new Header(size, blocksPerPixel, subjectKind, labels, heights != null, false,
                        blocks == null ? null : blocks.names(), raised, voxelCount, runCount))
                .getBytes(StandardCharsets.UTF_8);
        int cells = (size + 2) * (size + 2);
        int length = aligned(Integer.BYTES + header.length) + aligned(cells * Short.BYTES) * 2
                + (heights == null ? 0 : cells * Float.BYTES)
                + (blocks == null ? 0 : aligned(cells * Short.BYTES) * 3 + aligned(raised * Short.BYTES) * 2)
                + (voxels == null ? 0 : aligned(voxelCount) * 4 + aligned(voxelCount * Short.BYTES) * 2 + aligned(voxels.shades().length * Short.BYTES))
                + (runs == null ? 0 : aligned(cells * Short.BYTES) + aligned(runCount * Short.BYTES) * 4 + aligned(runCount) * 3);
        ByteBuffer buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(header.length).put(header);
        buffer.position(aligned(buffer.position()));
        putShorts(buffer, subjects);
        putShorts(buffer, regions);
        if (heights != null) {
            buffer.asFloatBuffer().put(heights);
            buffer.position(buffer.position() + cells * Float.BYTES);
        }
        if (blocks != null) {
            putBlocks(buffer, blocks);
        }
        if (voxels != null) {
            putVoxels(buffer, voxels);
        }
        if (runs != null) {
            putRuns(buffer, runs);
        }
        return buffer.array();
    }

    private static void putBlocks(ByteBuffer buffer, TileBlocks blocks) {
        putShorts(buffer, blocks.ground());
        putShorts(buffer, blocks.cover());
        putShorts(buffer, blocks.raisedCounts());
        putShorts(buffer, blocks.raisedY());
        putShorts(buffer, blocks.raised());
    }

    private static void putVoxels(ByteBuffer buffer, TileBlocks.Voxels voxels) {
        putBytes(buffer, voxels.x());
        putBytes(buffer, voxels.z());
        putShorts(buffer, voxels.y());
        putShorts(buffer, voxels.blocks());
        putBytes(buffer, voxels.faces());
        putBytes(buffer, voxels.lights());
        putShorts(buffer, voxels.shades());
    }

    private static void putRuns(ByteBuffer buffer, TileBlocks.Runs runs) {
        putShorts(buffer, runs.counts());
        putShorts(buffer, runs.bottoms());
        putShorts(buffer, runs.tops());
        putShorts(buffer, runs.blocks());
        putShorts(buffer, runs.covers());
        putBytes(buffer, runs.coverShares());
        putBytes(buffer, runs.lights());
        putBytes(buffer, runs.occlusions());
    }

    private static void putBytes(ByteBuffer buffer, byte[] values) {
        buffer.put(values);
        buffer.position(aligned(buffer.position()));
    }

    private static void putShorts(ByteBuffer buffer, short[] grid) {
        buffer.asShortBuffer().put(grid);
        buffer.position(aligned(buffer.position() + grid.length * Short.BYTES));
    }

    private static int aligned(int bytes) {
        return (bytes + ALIGNMENT_BYTES - 1) / ALIGNMENT_BYTES * ALIGNMENT_BYTES;
    }

    private record Header(int size, double blocksPerPixel, String subjectKind, List<Label> labels, boolean heights,
                          boolean pickNoise, List<String> blocks, int raised, int voxels, int runs) {
    }
}
