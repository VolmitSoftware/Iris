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
package art.arcane.iris.studio.map.blocks;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * The blocks of the studio's map tiles, from chunks generated for the studio alone. Safe to use from several threads;
 * each tile is sampled on its caller's, its chunks on threads of their own.
 */
public final class BlockTiles {
    private static final Map<String, String> KEYS_PLAYERS_SEE = new ConcurrentHashMap<>();
    private final GeneratedChunks generated;

    public BlockTiles(Engine engine) {
        this.generated = new GeneratedChunks(Objects.requireNonNull(engine, "engine"));
    }

    /**
     * The blocks of a tile and its ring, on top of each of its columns from {@code source}, with the solid blocks raised
     * above them.
     *
     * @param tileSize  the tile's pixels across, without its ring
     * @param startX    the world X of the tile's first pixel
     * @param startZ    the world Z of the tile's first pixel
     * @param withShape whether the tile also carries the ground's shape in 3D: every block seen from the open air in a
     *                  tile of a block a pixel, the runs of solid blocks of each cell's area in a coarser one
     * @throws IllegalArgumentException when the tile is coarser than the source is drawn at
     * @throws CancellationException    as soon as {@code cancelled} answers true
     */
    public Sampled sample(int tileSize, double blocksPerPixel, double startX, double startZ, BlockSource source, boolean withShape,
                          BooleanSupplier cancelled) {
        if (blocksPerPixel > source.largestBlocksPerPixel()) {
            throw new IllegalArgumentException("Blocks from " + source.id() + " are drawn at " + source.largestBlocksPerPixel()
                    + " blocks per pixel or finer");
        }
        TileGrid grid = new TileGrid(tileSize + 2, startX - blocksPerPixel, startZ - blocksPerPixel, blocksPerPixel, cancelled);
        ColumnTops tops = topsOf(source).prepared(grid);
        int cells = grid.size() * grid.size();
        short[] ground = new short[cells];
        short[] cover = new short[cells];
        short[] raisedCounts = new short[cells];
        ShortArrayList raisedY = new ShortArrayList();
        ShortArrayList raised = new ShortArrayList();
        float[] groundHeights = new float[cells];
        BlockNames names = new BlockNames();
        for (int gridZ = 0; gridZ < grid.size(); gridZ++) {
            checkCancelled(cancelled);
            int worldZ = (int) Math.floor(grid.worldZ(gridZ));
            for (int gridX = 0; gridX < grid.size(); gridX++) {
                int cell = gridZ * grid.size() + gridX;
                ColumnTops.ColumnTop top = tops.at((int) Math.floor(grid.worldX(gridX)), worldZ);
                ground[cell] = names.indexOf(top.ground());
                cover[cell] = names.indexOf(top.cover());
                ColumnTops.Raised raisedHere = top.raised();
                raisedCounts[cell] = (short) raisedHere.count();
                raisedY.addElements(raisedY.size(), raisedHere.ys());
                for (String block : raisedHere.blocks()) {
                    raised.add(names.indexOf(block));
                }
                groundHeights[cell] = top.groundY();
            }
        }
        TileBlocks.Voxels voxels = withShape && blocksPerPixel == 1D ? voxelsOf(tops, startX, startZ, tileSize, names) : null;
        TileBlocks.Runs runs = withShape && blocksPerPixel > 1D ? runsOf(tops, grid, names) : null;
        TileBlocks blocks = new TileBlocks(names.names(), ground, cover, raisedCounts, raisedY.toShortArray(), raised.toShortArray(), voxels, runs);
        return new Sampled(blocks, groundHeights);
    }

    /**
     * @param groundHeights the height of each cell's ground above the dimension's bottom: the terrain's top as generated,
     *                      under what stands on it
     */
    public record Sampled(TileBlocks blocks, float[] groundHeights) {
    }

    private static TileBlocks.Runs runsOf(ColumnTops tops, TileGrid grid, BlockNames names) {
        short[] counts = new short[grid.size() * grid.size()];
        ShortArrayList bottoms = new ShortArrayList();
        ShortArrayList runTops = new ShortArrayList();
        ShortArrayList blocks = new ShortArrayList();
        ShortArrayList covers = new ShortArrayList();
        ByteArrayList coverShares = new ByteArrayList();
        ByteArrayList lights = new ByteArrayList();
        ByteArrayList occlusions = new ByteArrayList();
        for (int gridZ = 0; gridZ < grid.size(); gridZ++) {
            int worldZ = (int) Math.floor(grid.worldZ(gridZ));
            for (int gridX = 0; gridX < grid.size(); gridX++) {
                ColumnTops.AreaRuns area = tops.runsAt((int) Math.floor(grid.worldX(gridX)), worldZ);
                if (area == null) {
                    return null;
                }
                counts[gridZ * grid.size() + gridX] = (short) area.tops().length;
                bottoms.addElements(bottoms.size(), area.bottoms());
                runTops.addElements(runTops.size(), area.tops());
                for (int run = 0; run < area.tops().length; run++) {
                    blocks.add(names.indexOf(area.blocks()[run]));
                    covers.add(names.indexOf(area.covers()[run]));
                }
                coverShares.addElements(coverShares.size(), area.coverShares());
                lights.addElements(lights.size(), area.lights());
                occlusions.addElements(occlusions.size(), area.occlusions());
            }
        }
        return new TileBlocks.Runs(counts, bottoms.toShortArray(), runTops.toShortArray(), blocks.toShortArray(), covers.toShortArray(),
                coverShares.toByteArray(), lights.toByteArray(), occlusions.toByteArray());
    }

    // Only a tile of a block a pixel shows its blocks one by one; coarser ones show the tops of their columns.
    private static TileBlocks.Voxels voxelsOf(ColumnTops tops, double startX, double startZ, int size, BlockNames names) {
        ColumnTops.TileVoxels found = tops.voxelsIn((int) Math.floor(startX), (int) Math.floor(startZ), size);
        if (found == null) {
            return null;
        }
        short[] blocks = new short[found.blocks().length];
        for (int at = 0; at < blocks.length; at++) {
            blocks[at] = names.indexOf(found.blocks()[at]);
        }
        return new TileBlocks.Voxels(found.x(), found.z(), found.y(), blocks, found.faces(), found.lights(), found.shades());
    }

    private ColumnTops topsOf(BlockSource source) {
        return switch (source) {
            case GENERATED -> generated;
        };
    }

    // A plugin's block is generated as itself but written as a vanilla state, which is what the studio can draw.
    private static String keyPlayersSee(String key) {
        return KEYS_PLAYERS_SEE.computeIfAbsent(key, known -> {
            NativeBlockState state = B.getStateOrNull(known, false);
            return state != null && state.isCustom() ? state.placementBaseState().key() : known;
        });
    }

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Map tile render cancelled");
        }
    }

    /** The blocks one tile meets, each named once, in the order the tile met them. */
    private static final class BlockNames {
        private final Map<String, Short> indices = new HashMap<>();
        private final List<String> names = new ArrayList<>();

        short indexOf(String block) {
            return block == null ? TileBlocks.NO_BLOCK : indices.computeIfAbsent(block, this::add);
        }

        private short add(String block) {
            names.add(block);
            return (short) (names.size() - 1);
        }

        List<String> names() {
            return names.stream().map(BlockTiles::keyPlayersSee).toList();
        }
    }

}
