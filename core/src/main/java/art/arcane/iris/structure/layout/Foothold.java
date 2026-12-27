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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.pack.value.IrisPosition;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/** How an object stands in land that stays as it is. Only the columns it stands in count, not the rest of its plot. */
final class Foothold {
    /** About how many of its columns are looked at before all of them are. */
    private static final int SAMPLES = 144;
    /** One in so many columns may lie in a pit or on a rock that does not count. */
    private static final int FEW = 20;
    private static final double MAX_WATER = 0.1D;
    /** The share of its columns that may end over lower land, like the edge of a boulder on a slope. */
    private static final double MAX_HANGING = 0.2D;
    /** How far apart the columns are that are looked at for caves. */
    private static final int CAVE_STEP = 2;

    private final IrisSiteLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final PieceDraw.Option option;
    private final long seed;
    private final Map<BlockFace, Foot> feet = new EnumMap<>(BlockFace.class);

    /** @param seed what the object is baked from */
    Foothold(IrisSiteLayout settings, LayoutContext context, PieceDraw.Option option, long seed) {
        this.settings = settings;
        this.context = context;
        this.terrain = context.terrain();
        this.option = option;
        this.seed = seed;
    }

    long seed() {
        return seed;
    }

    /** What the object finds with its middle at the position. */
    Ground at(int x, int z, BlockFace front) {
        Foot foot = feet.computeIfAbsent(front, this::foot);
        if (foot.columns().isEmpty()) {
            return new Ground(terrain.ground(x, z), 0, 1, null);
        }
        int length = Math.max(foot.bounds().width(), foot.bounds().depth());
        int allowed = SiteGrounds.allowedRise(settings, foot.bounds());
        if (rise(heights(foot.samples(), x, z)) > allowed) {
            return Ground.refused(LayoutRefusal.TOO_STEEP);
        }
        if (!context.entersWater() && foot.columns().longStream().filter(column -> terrain.isWater(x + GroundWorks.x(column), z + GroundWorks.z(column))).count() > MAX_WATER * foot.columns().size()) {
            return Ground.refused(LayoutRefusal.WATER);
        }
        int[] heights = heights(foot.columns(), x, z);
        int height = heights[heights.length / 2];
        if (!terrain.allows(height)) {
            return Ground.refused(LayoutRefusal.OUTSIDE_WORLD);
        }
        return rise(heights) > allowed || hangs(foot, x, height, z) ? Ground.refused(LayoutRefusal.TOO_STEEP) : new Ground(height, rise(heights), length, null);
    }

    /** The column nearest to its middle that it stands in, with the ground there; the middle itself when no column is known. */
    IrisPosition nearest(int x, int height, int z, BlockFace front) {
        Foot foot = feet.computeIfAbsent(front, this::foot);
        int lowest = height - SiteGrounds.allowedRise(settings, foot.bounds());
        IrisPosition nearest = new IrisPosition(x, height, z);
        long least = Long.MAX_VALUE;
        for (int index = 0; index < foot.columns().size(); index++) {
            long column = foot.columns().getLong(index);
            long away = (long) GroundWorks.x(column) * GroundWorks.x(column) + (long) GroundWorks.z(column) * GroundWorks.z(column);
            int ground = terrain.ground(x + GroundWorks.x(column), z + GroundWorks.z(column));
            if (away < least && ground >= lowest) {
                least = away;
                nearest = new IrisPosition(x + GroundWorks.x(column), ground, z + GroundWorks.z(column));
            }
        }
        return nearest;
    }

    /** Whether the biome in the middle is one the object belongs in, and those at the edges of what it stands in ones it may reach over. */
    boolean suits(int x, int z, BlockFace front) {
        return terrain.suits(x, z) && feet.computeIfAbsent(front, this::foot).edges().longStream()
                .allMatch(column -> terrain.suitsEdge(x + GroundWorks.x(column), z + GroundWorks.z(column)));
    }

    /** Whether it would stand over a cave. */
    boolean isHollow(int x, int z, BlockFace front) {
        LongArrayList columns = new LongArrayList();
        thinned(feet.computeIfAbsent(front, this::foot).columns(), CAVE_STEP).forEach((long column) -> columns.add(GroundWorks.key(x + GroundWorks.x(column), z + GroundWorks.z(column))));
        terrain.expectCaves(columns);
        return columns.longStream().anyMatch(column -> terrain.hole(GroundWorks.x(column), terrain.ground(GroundWorks.x(column), GroundWorks.z(column)), GroundWorks.z(column)) > LayoutTerrain.MAX_HOLE);
    }

    /** Whether a good part of what should be in the ground ends above it. */
    private boolean hangs(Foot foot, int x, int height, int z) {
        int hanging = 0;
        for (Long2IntMap.Entry sole : Long2IntMaps.fastIterable(foot.soles())) {
            if (terrain.ground(x + GroundWorks.x(sole.getLongKey()), z + GroundWorks.z(sole.getLongKey())) < height + sole.getIntValue() - 1) {
                hanging++;
            }
        }
        return hanging > MAX_HANGING * foot.soles().size();
    }

    private int[] heights(LongArrayList columns, int x, int z) {
        int[] heights = new int[columns.size()];
        for (int index = 0; index < heights.length; index++) {
            heights[index] = terrain.ground(x + GroundWorks.x(columns.getLong(index)), z + GroundWorks.z(columns.getLong(index)));
        }
        Arrays.sort(heights);
        return heights;
    }

    /** Without the few columns that lie in a pit or on a rock. */
    private static int rise(int[] heights) {
        return heights[heights.length - 1 - heights.length / FEW] - heights[heights.length / FEW];
    }

    /** The columns on a grid of that many blocks, or all when none is on it. */
    private static LongArrayList thinned(LongArrayList columns, int step) {
        LongArrayList thinned = new LongArrayList();
        columns.forEach((long column) -> {
            if (GroundWorks.x(column) % step == 0 && GroundWorks.z(column) % step == 0) {
                thinned.add(column);
            }
        });
        return thinned.isEmpty() ? columns : thinned;
    }

    /** Where the object stands around its middle; nowhere when that is not known, so that no place is refused for it. */
    private Foot foot(BlockFace front) {
        LayoutBounds plot = option.size().footprint(0, 0, front);
        PieceOutline outline = context.pieces().knowsOutlines()
                ? context.outline(new PlannedPiece(option.key(), 0, 1 - option.entry().getSink(), 0, front, context.style(), seed, plot)) : PieceOutline.NONE;
        LongArrayList columns = new LongArrayList(outline.level());
        LongArrayList edges = new LongArrayList();
        LayoutBounds bounds = new LayoutBounds(0, 0, 0, 0);
        if (!columns.isEmpty()) {
            long west = columns.getLong(0);
            long east = west;
            long north = west;
            long south = west;
            for (int index = 1; index < columns.size(); index++) {
                long column = columns.getLong(index);
                west = GroundWorks.x(column) < GroundWorks.x(west) ? column : west;
                east = GroundWorks.x(column) > GroundWorks.x(east) ? column : east;
                north = GroundWorks.z(column) < GroundWorks.z(north) ? column : north;
                south = GroundWorks.z(column) > GroundWorks.z(south) ? column : south;
            }
            edges.addElements(0, new long[]{west, east, north, south});
            bounds = new LayoutBounds(GroundWorks.x(west), GroundWorks.z(north), GroundWorks.x(east), GroundWorks.z(south));
        }
        return new Foot(columns, thinned(columns, Math.max(1, (int) Math.sqrt((double) columns.size() / SAMPLES))), edges, bounds, outline.soles());
    }

    /**
     * @param columns the columns it stands in, counted from its middle
     * @param samples some of them, spread over all
     * @param edges   the farthest of them to each side
     * @param soles   the lowest height it reaches in its columns, counted from ground of height 0
     */
    private record Foot(LongArrayList columns, LongArrayList samples, LongArrayList edges, LayoutBounds bounds, Long2IntMap soles) {
    }

    /**
     * @param height  the middle one of the heights of its columns
     * @param rise    how far those are apart
     * @param length  how far its columns reach
     * @param refusal why it can not stand there; null when it can
     */
    record Ground(int height, int rise, int length, LayoutRefusal refusal) {
        private static Ground refused(LayoutRefusal refusal) {
            return new Ground(0, 0, 1, refusal);
        }
    }
}
