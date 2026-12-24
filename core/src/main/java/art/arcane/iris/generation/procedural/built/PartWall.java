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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

@Description("A straight wall running from side to side, with openings, pillars, battlements or a broken top. Its front faces south.")
public final class PartWall implements BuiltPart {
    /** Blocks over which the height of a broken top changes. */
    private static final double BREAK_LENGTH = 3;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from end to end.")
    private ProceduralValue length = ProceduralValue.constant(9);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from bottom to top, without battlements.")
    private ProceduralValue height = ProceduralValue.constant(4);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from front to back. Battlements on a wall three or more blocks thick leave a walk behind them.")
    private ProceduralValue thickness = ProceduralValue.constant(1);

    @Description("The openings through it.")
    @ArrayType(type = WallGaps.class)
    private List<WallGaps> openings = List.of();

    @Description("If true the top has battlements.")
    private boolean battlements = false;

    @Description("If true a ledge of the trim role covers the top.")
    private boolean coping = false;

    @MinNumber(PackLimits.MIN_PILLAR_SPACING)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from one pillar in front of the wall to the next. Unset, it has none.")
    @Unset(UnsetValue.NONE)
    private ProceduralValue pillars;

    @Description("If true the pillars slope back to the wall below its top, like buttresses.")
    private boolean sloped = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much of the top has crumbled away.")
    private double broken = 0;

    double broken() {
        return broken;
    }

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildBox box = site.standing(Rolled.blocks(length, 9, 1, PackLimits.MAX_BUILDING_SIZE, rng),
                Rolled.blocks(height, 4, 1, PackLimits.MAX_BUILDING_SIZE, rng), Rolled.blocks(thickness, 1, 1, PackLimits.MAX_BUILDING_SIZE, rng));
        int apart = pillars == null ? 0 : Rolled.blocks(pillars, 4, PackLimits.MIN_PILLAR_SPACING, PackLimits.MAX_BUILDING_SIZE, rng);
        int[] tops = tops(box, rng);
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int y = 0; y <= tops[x - box.minX()]; y++) {
                    site.put(x, y, z, BuildBlock.of(null));
                }
            }
        }
        for (WallGaps gaps : openings == null ? List.<WallGaps>of() : openings) {
            open(site, box, gaps, rng);
        }
        int topY = box.maxY();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            if (tops[x - box.minX()] == box.maxY()) {
                topY = Math.max(topY, crown(site, box, x));
            }
        }
        if (apart > 0) {
            drawPillars(site, box, tops, apart);
        }
        return new BuildBox(box.minX(), 0, box.minZ(), box.maxX(), topY, box.maxZ() + (apart > 0 ? 1 : 0));
    }

    /** The highest block of each column. */
    private int[] tops(BuildBox box, RNG rng) {
        int[] tops = new int[box.width()];
        double from = broken > 0 ? rng.nextDouble() : 0;
        double to = broken > 0 ? rng.nextDouble() : 0;
        for (int column = 0; column < tops.length; column++) {
            if (broken > 0 && column > 0 && column % (int) BREAK_LENGTH == 0) {
                from = to;
                to = rng.nextDouble();
            }
            double blend = column % BREAK_LENGTH / BREAK_LENGTH;
            double lost = broken <= 0 ? 0 : box.height() * broken * (0.35 + 1.1 * (from + (to - from) * blend)) + rng.nextDouble() - 0.5;
            tops[column] = Math.clamp(box.maxY() - Math.round(lost), 0, box.maxY());
        }
        return tops;
    }

    private void open(BuildSite site, BuildBox box, WallGaps gaps, RNG rng) {
        int wide = Rolled.blocks(gaps.width(), 1, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        int tall = Rolled.blocks(gaps.height(), 2, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        int bottomY = Rolled.blocks(gaps.sill(), 1, 0, PackLimits.MAX_BUILDING_SIZE, rng);
        int count = Math.min(Rolled.blocks(gaps.count(), 1, 0, PackLimits.MAX_BUILDING_SIZE, rng), (box.width() - 1) / (wide + 1));
        int topY = Math.min(box.maxY() - 1, bottomY + tall - 1);
        OpeningShape shape = gaps.shape().fitting(wide, topY - bottomY + 1);
        for (int index = 0; index < count; index++) {
            int start = box.minX() + (int) Math.floor((2 * index + 1) * box.width() / (2D * count) - (wide - 1) / 2D);
            for (int x = start; x < start + wide; x++) {
                for (int y = bottomY; y <= topY; y++) {
                    OpeningShape.Cell cell = shape.cell(x - start, y - bottomY, wide, topY - bottomY + 1);
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        if (cell == OpeningShape.Cell.WALL || !site.has(x, y, z)) {
                            continue;
                        }
                        if (cell != OpeningShape.Cell.OPEN) {
                            BlockShape stairs = BlockShape.facing(BlockForm.STAIRS, 2 * (x - start) < wide - 1 ? BlockFace.WEST : BlockFace.EAST);
                            site.put(x, y, z, BuildBlock.of(null, cell == OpeningShape.Cell.UPPER_STAIRS ? stairs.onUpperHalf() : stairs));
                        } else if (gaps.filled() && z == (box.minZ() + box.maxZ()) / 2) {
                            site.put(x, y, z, BuildBlock.of(BuildRole.WINDOW.key(), BlockShape.of(BlockForm.PANE)));
                        } else {
                            site.clear(x, y, z);
                        }
                    }
                }
            }
        }
    }

    /** Tops one column with battlements or a ledge; returns the height of its highest block. */
    private int crown(BuildSite site, BuildBox box, int x) {
        int y = box.maxY() + 1;
        if (!battlements) {
            for (int z = box.minZ(); coping && z <= box.maxZ(); z++) {
                site.put(x, y, z, BuildBlock.of(BuildRole.TRIM.key(), BlockShape.of(BlockForm.SLAB)));
            }
            return coping ? y : box.maxY();
        }
        boolean merlon = Math.floorMod(x - box.minX(), 2) == 0;
        for (int z : box.depth() >= 3 ? new int[]{box.minZ(), box.maxZ()} : new int[]{box.maxZ()}) {
            if (merlon) {
                site.put(x, y, z, BuildBlock.of(null));
            } else {
                site.put(x, y, z, BuildBlock.of(BuildRole.TRIM.key(), BlockShape.of(BlockForm.SLAB)));
            }
        }
        return y;
    }

    private void drawPillars(BuildSite site, BuildBox box, int[] tops, int apart) {
        int count = Math.max(1, (int) Math.round((box.width() - 1D) / apart));
        for (int index = 0; index <= count; index++) {
            int x = box.minX() + Math.round((box.width() - 1F) * index / count);
            int top = tops[x - box.minX()];
            int stop = sloped ? Math.max(0, top - 1) : top;
            for (int y = 0; y <= stop && site.has(x, y, box.maxZ()); y++) {
                boolean slope = sloped && y == stop && top > 0;
                site.put(x, y, box.maxZ() + 1, BuildBlock.of(BuildRole.TRIM.key(), slope ? BlockShape.facing(BlockForm.STAIRS, BlockFace.NORTH) : BlockShape.FULL));
            }
        }
    }
}
