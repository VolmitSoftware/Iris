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
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class StudioTileTest {
    private static final int SIZE = 2;
    private static final int CELLS = (SIZE + 2) * (SIZE + 2);
    private static final short STONE = 0;
    private static final short LEAVES = 1;
    private static final short RAISED_Y = 70;
    private static final short VOXEL_Y = 64;
    private static final byte UP_ONLY = 0b10;
    private static final short UP_SHADE = 0x0F;

    @Test
    public void aTileWithBlocksLaysEachGridWhereTheStudioReadsIt() {
        ByteBuffer bytes = ByteBuffer.wrap(tileWithBlocks().encode(new Gson())).order(ByteOrder.LITTLE_ENDIAN);
        int headerLength = bytes.getInt();
        byte[] header = new byte[headerLength];
        bytes.get(header);
        JsonObject read = JsonParser.parseString(new String(header, StandardCharsets.UTF_8)).getAsJsonObject();
        int gridBytes = aligned(CELLS * Short.BYTES);
        int groundAt = aligned(Integer.BYTES + headerLength) + gridBytes * 2 + CELLS * Float.BYTES;
        int raisedYAt = groundAt + gridBytes * 3;
        int voxelsAt = raisedYAt + aligned(Short.BYTES) * 2;

        assertEquals(List.of("minecraft:stone", "minecraft:oak_leaves"), List.of(read.getAsJsonArray("blocks").get(0).getAsString(),
                read.getAsJsonArray("blocks").get(1).getAsString()));
        assertEquals(1, read.get("raised").getAsInt());
        assertEquals(1, read.get("voxels").getAsInt());
        assertEquals(-1, read.get("runs").getAsInt());
        assertEquals(STONE, bytes.getShort(groundAt));
        assertEquals(RAISED_Y, bytes.getShort(raisedYAt));
        assertEquals(LEAVES, bytes.getShort(raisedYAt + aligned(Short.BYTES)));
        assertEquals(VOXEL_Y, bytes.getShort(voxelsAt + aligned(1) * 2));
        assertEquals(UP_ONLY, bytes.get(voxelsAt + aligned(1) * 2 + aligned(Short.BYTES) * 2));
        assertEquals(UP_SHADE, bytes.getShort(voxelsAt + aligned(1) * 4 + aligned(Short.BYTES) * 2));
        assertEquals("the shades end the tile", voxelsAt + aligned(1) * 4 + aligned(Short.BYTES) * 3, bytes.capacity());
    }

    private static StudioTile tileWithBlocks() {
        short[] labels = new short[CELLS];
        short[] ground = new short[CELLS];
        short[] cover = new short[CELLS];
        short[] raisedCounts = new short[CELLS];
        Arrays.fill(cover, TileBlocks.NO_BLOCK);
        raisedCounts[0] = 1;
        TileBlocks.Voxels voxels = new TileBlocks.Voxels(new byte[]{0}, new byte[]{0}, new short[]{VOXEL_Y}, new short[]{STONE},
                new byte[]{UP_ONLY}, new byte[]{15}, new short[]{UP_SHADE});
        TileBlocks blocks = new TileBlocks(List.of("minecraft:stone", "minecraft:oak_leaves"), ground, cover, raisedCounts,
                new short[]{RAISED_Y}, new short[]{LEAVES}, voxels, null);
        StudioTile tile = new StudioTile(SIZE, 1D, "BIOME", List.of(), labels, labels, new float[CELLS]);
        return tile.withBlocks(blocks, new float[CELLS]);
    }

    private static int aligned(int bytes) {
        return (bytes + Integer.BYTES - 1) / Integer.BYTES * Integer.BYTES;
    }
}
