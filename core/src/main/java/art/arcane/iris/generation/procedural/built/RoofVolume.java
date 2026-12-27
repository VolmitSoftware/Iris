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
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * What a roof fills in half blocks, before it is cut into whole blocks, slabs and stairs. Unlike a height for every column
 * this can swell, curl under and hang over. Block x covers the numbers from x to x + 1.
 */
final class RoofVolume {
    /** The half blocks of eight that make a block part of the roof. */
    private static final int LEAST_HALVES = 4;
    /** The skin of a roof with an inside, in half blocks. */
    private static final int THICK = 2;
    private static final int MOST_PASSES = 4;
    /** The steps to the blocks that meet one at an edge, one for each pair. */
    private static final int[][] EDGES = {{1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {1, 0, 1}, {1, 0, -1}};

    /** Whether a point belongs to a shape. */
    interface Inside {
        boolean at(double x, double z);
    }

    /** Whether something is so of a column. */
    interface Columns {
        boolean at(int x, int z);
    }

    /** Where a point stands to a roof with an inside. */
    enum Part {
        OUTSIDE, INSIDE,
        /** A wall the roof closes itself with, drawn whatever is around it. */
        WALL,
        /** Where the roof ends without closing itself, as under its eaves. */
        BEYOND
    }

    /** What a roof is like over one point, from bottom to top. */
    interface Column {
        Part at(double y);
    }

    /** A roof of which only the skin is drawn. */
    interface Shell {
        Column at(double x, double z);

        /** Whether the house goes on under the column, and the roof does not only reach out over it. */
        boolean covers(int x, int z);

        double from();

        double to();
    }

    interface Blocks {
        void at(int x, int y, int z, BlockShape shape);
    }

    private final BuildBox area;
    private final Columns walls;
    private final int firstY;
    private final Int2ObjectOpenHashMap<BitSet> layers = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<BitSet> hollows = new Int2ObjectOpenHashMap<>();
    /** The hollows over the house, where no other roof goes on. */
    private final Int2ObjectOpenHashMap<BitSet> attics = new Int2ObjectOpenHashMap<>();
    private FloorGrid bottoms;
    private int lowest = Integer.MAX_VALUE;
    private int highest = Integer.MIN_VALUE;

    /**
     * @param walls  the columns under which the house goes on, so the roof is open to it there
     * @param firstY the first layer on top of the walls
     */
    RoofVolume(BuildBox area, Columns walls, int firstY) {
        this.area = area;
        this.walls = walls;
        this.firstY = firstY;
    }

    /** Fills the points of a shape over the half layers whose middle lies between two heights. */
    void fill(double from, double to, BuildBox columns, Inside shape) {
        for (int half = (int) Math.ceil(2 * from - 0.5); (half + 0.5) / 2 < to; half++) {
            for (int east = 2 * Math.max(area.minX(), columns.minX()); east < 2 * Math.min(area.maxX(), columns.maxX()) + 2; east++) {
                for (int south = 2 * Math.max(area.minZ(), columns.minZ()); south < 2 * Math.min(area.maxZ(), columns.maxZ()) + 2; south++) {
                    if (shape.at((east + 0.5) / 2, (south + 0.5) / 2)) {
                        set(east, half, south);
                    }
                }
            }
        }
    }

    /** Fills the skin of a roof one block thick. Where it runs into another one, the skin inside of either goes with {@link #join}. */
    void fillShell(BuildBox columns, Shell shell) {
        BuildBox around = columns.grown(1);
        int fromY = (int) Math.floor(2 * shell.from()) - THICK;
        int width = 2 * around.width();
        int depth = 2 * around.depth();
        int height = (int) Math.ceil(2 * shell.to()) + THICK - fromY;
        Part[][][] parts = new Part[width][depth][height];
        for (int east = 0; east < width; east++) {
            for (int south = 0; south < depth; south++) {
                Column column = shell.at(around.minX() + (east + 0.5) / 2, around.minZ() + (south + 0.5) / 2);
                for (int up = 0; up < height; up++) {
                    parts[east][south][up] = column.at((fromY + up + 0.5) / 2);
                }
            }
        }
        for (int east = THICK; east < width - THICK; east++) {
            for (int south = THICK; south < depth - THICK; south++) {
                for (int up = THICK; up < height - THICK; up++) {
                    if (parts[east][south][up] != Part.INSIDE && parts[east][south][up] != Part.WALL || !area.contains(around.minX() + east / 2, area.minY(), around.minZ() + south / 2)) {
                        continue;
                    }
                    boolean skin = parts[east][south][up] == Part.WALL || parts[east - THICK][south][up] == Part.OUTSIDE || parts[east + THICK][south][up] == Part.OUTSIDE
                            || parts[east][south - THICK][up] == Part.OUTSIDE || parts[east][south + THICK][up] == Part.OUTSIDE
                            || parts[east][south][up - THICK] == Part.OUTSIDE || parts[east][south][up + THICK] == Part.OUTSIDE;
                    int atX = 2 * around.minX() + east;
                    int atZ = 2 * around.minZ() + south;
                    if (skin) {
                        set(atX, fromY + up, atZ);
                    } else {
                        hollows.computeIfAbsent(fromY + up, ignored -> new BitSet()).set(index(atX, atZ));
                        if (shell.covers(around.minX() + east / 2, around.minZ() + south / 2)) {
                            attics.computeIfAbsent(fromY + up, ignored -> new BitSet()).set(index(atX, atZ));
                        }
                    }
                }
            }
        }
    }

    /** Opens every roof to those that run into it, and joins blocks of the skin that would only meet at an edge. */
    void join() {
        attics.forEach((half, attic) -> {
            if (layers.containsKey((int) half)) {
                layers.get((int) half).andNot(attic);
            }
        });
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (walls.at(x, z)) {
                    openBelowRoof(x, z);
                }
            }
        }
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                thicken(x, z);
            }
        }
        fillCutThrough();
        int passes = 0;
        while (passes < MOST_PASSES && joinBlocks()) {
            passes++;
        }
    }

    private void openBelowRoof(int x, int z) {
        for (int half = lowest; half < 2 * firstY && half <= highest; half++) {
            BitSet layer = layers.get(half);
            for (int corner = 0; layer != null && corner < 4; corner++) {
                layer.clear(index(2 * x + (corner & 1), 2 * z + (corner >> 1)));
            }
        }
    }

    /** Whether blocks were added, which may in turn meet others only at an edge. */
    private boolean joinBlocks() {
        boolean added = false;
        for (int y = Math.floorDiv(lowest, 2); y <= Math.floorDiv(highest, 2); y++) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    for (int[] beside : EDGES) {
                        added |= joinAcross(x, y, z, beside);
                    }
                }
            }
        }
        return added;
    }

    /** Gives a column whose skin is spread over too many blocks to fill one of them a slab. */
    private void thicken(int x, int z) {
        int fullest = lowest;
        int most = 0;
        for (int half = lowest; half <= highest; half++) {
            if (isFilled(x, Math.floorDiv(half, 2), z)) {
                return;
            }
            int filled = filledIn(half, x, z);
            if (filled > most) {
                most = filled;
                fullest = half;
            }
        }
        if (most > 0) {
            fillLayer(x, fullest, z);
        }
    }

    /** How many of the four half blocks of a column are filled in a half layer. */
    private int filledIn(int half, int x, int z) {
        return Integer.bitCount(halves(x, Math.floorDiv(half, 2), z) >> 4 * Math.floorMod(half, 2) & 15);
    }

    private void fillLayer(int x, int half, int z) {
        for (int corner = 0; corner < 4; corner++) {
            fillHalf(2 * x + (corner & 1), half, 2 * z + (corner >> 1));
        }
    }

    /** Fills the blocks a steep part of the skin goes through without filling enough of them. */
    private void fillCutThrough() {
        List<int[]> cut = new ArrayList<>();
        for (int y = Math.floorDiv(lowest, 2); y <= Math.floorDiv(highest, 2); y++) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    if (isCutThrough(x, y, z)) {
                        cut.add(new int[]{x, y, z});
                    }
                }
            }
        }
        cut.forEach(block -> fillBlock(block[0], block[1], block[2]));
    }

    private boolean isCutThrough(int x, int y, int z) {
        if (isFilled(x, y, z) || !isFilled(x, y - 1, z) || halves(x, y, z) == 0) {
            return false;
        }
        for (BlockFace side : BlockFace.values()) {
            if (side.stepY() == 0 && isFilled(x + side.stepX(), y + 1, z + side.stepZ()) && !isFilled(x + side.stepX(), y, z + side.stepZ())) {
                return true;
            }
        }
        return false;
    }

    /** Fills one of the two blocks beside both of a pair that only meets at an edge; no more of it than the pair needs. */
    private boolean joinAcross(int x, int y, int z, int[] step) {
        if (!isFilled(x, y, z) || !isFilled(x + step[0], y + step[1], z + step[2])) {
            return false;
        }
        boolean climbs = step[1] != 0;
        int[] first = climbs ? new int[]{x + step[0], y, z + step[2]} : new int[]{x + step[0], y, z};
        int[] second = climbs ? new int[]{x, y + step[1], z} : new int[]{x, y, z + step[2]};
        if (isStanding(first[0], first[1], first[2]) || isStanding(second[0], second[1], second[2])) {
            return false;
        }
        if (!climbs && (isJoinedAt(y - 1, x, z, first, second) || isJoinedAt(y + 1, x, z, first, second))) {
            return false;
        }
        boolean isFirst = insideOf(first) >= insideOf(second);
        int[] inner = isFirst ? first : second;
        if (!area.contains(inner[0], area.minY(), inner[2])) {
            return false;
        }
        for (int up = 0; up < 2; up++) {
            boolean needed = climbs ? isFirst == (up == 1) : filledIn(2 * y + up, x, z) + filledIn(2 * y + up, x + step[0], z + step[2]) >= LEAST_HALVES;
            if (needed) {
                fillLayer(inner[0], 2 * inner[1] + up, inner[2]);
            }
        }
        if (!isFilled(inner[0], inner[1], inner[2])) {
            fillBlock(inner[0], inner[1], inner[2]);
        }
        return true;
    }

    /** Whether two blocks that meet at an upright edge hold together through those above or below them. */
    private boolean isJoinedAt(int y, int x, int z, int[] first, int[] second) {
        return isStanding(x, y, z) && isStanding(first[0], y, second[2]) && (isStanding(first[0], y, first[2]) || isStanding(second[0], y, second[2]));
    }

    /** Whether a block of the roof or of the walls is there, unlike in the attic. */
    private boolean isStanding(int x, int y, int z) {
        return y < firstY && walls.at(x, z) || isFilled(x, y, z);
    }

    private int insideOf(int[] block) {
        return Integer.bitCount(halves(hollows, block[0], block[1], block[2]) | halves(layers, block[0], block[1], block[2]));
    }

    /** Whether the block is under the skin of a roof, and not part of it. */
    boolean isUnder(int x, int y, int z) {
        return !isFilled(x, y, z) && insideOf(new int[]{x, y, z}) >= LEAST_HALVES;
    }

    /** Whether the block is a slab or stairs of the roof in the upper half, with the space below them open. */
    boolean isOpenBelow(int x, int y, int z) {
        return !isHouse(x, y, z) && isFilled(x, y, z) && shapeAt(x, y, z).upper();
    }

    /** Whether the block is a slab or stairs whose open upper half is not closed toward {@code side}. */
    boolean isNotched(int x, int y, int z, BlockFace side) {
        if (isHouse(x, y, z) || !isFilled(x, y, z) || isPart(x, y + 1, z)) {
            return false;
        }
        BlockShape shape = shapeAt(x, y, z);
        boolean closed = shape.form() == BlockForm.FULL || shape.form() == BlockForm.STAIRS && shape.facing() == side && !shape.properties().containsValue("outer_left");
        return !shape.upper() && !closed;
    }

    private boolean isFilled(int x, int y, int z) {
        return Integer.bitCount(halves(x, y, z)) >= LEAST_HALVES;
    }

    void fillBlock(int x, int y, int z) {
        for (int half = 0; half < 8; half++) {
            fillHalf(2 * x + (half & 1), 2 * y + (half >> 2), 2 * z + (half >> 1 & 1));
        }
    }

    /** Fills one half block, counted in half blocks. */
    void fillHalf(int east, int up, int south) {
        if (area.contains(Math.floorDiv(east, 2), area.minY(), Math.floorDiv(south, 2))) {
            set(east, up, south);
        }
    }

    void fillBall(double x, double y, double z, double radius) {
        int minX = (int) Math.floor(x - radius);
        int minZ = (int) Math.floor(z - radius);
        BuildBox around = new BuildBox(minX, 0, minZ, (int) Math.floor(x + radius), 0, (int) Math.floor(z + radius));
        for (int half = (int) Math.ceil(2 * (y - radius) - 0.5); (half + 0.5) / 2 < y + radius; half++) {
            double up = (half + 0.5) / 2 - y;
            double left = radius * radius - up * up;
            double middle = (half + 0.5) / 2;
            fill(middle - 0.1, middle + 0.1, around, (px, pz) -> (px - x) * (px - x) + (pz - z) * (pz - z) <= left);
        }
    }

    /** Hands out the outer skin of the roof, thick enough that every block meets another by a side. */
    void eachBlock(Blocks blocks) {
        if (layers.isEmpty()) {
            return;
        }
        for (int y = Math.floorDiv(lowest, 2); y <= Math.floorDiv(highest, 2); y++) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    if (isHouse(x, y, z) || !isPart(x, y, z)) {
                        continue;
                    }
                    BlockShape shape = shapeAt(x, y, z);
                    if (shape != BlockShape.FULL || isSkin(x, y, z)) {
                        blocks.at(x, y, z, shape);
                    }
                }
            }
        }
    }

    int highestY() {
        return Math.floorDiv(highest, 2);
    }

    /** Whether the block belongs to the roof or to the house under it. */
    boolean isPart(int x, int y, int z) {
        return isHouse(x, y, z) || isFilled(x, y, z);
    }

    private boolean isHouse(int x, int y, int z) {
        return walls.at(x, z) && y < lowestIn(x, z);
    }

    /** The lowest block of the roof in a column; the first layer on the walls where it has none. */
    private int lowestIn(int x, int z) {
        if (bottoms == null) {
            bottoms = FloorGrid.over(area, firstY);
            bottoms.each((columnX, columnZ, ignored) -> {
                for (int y = Math.floorDiv(lowest, 2); y <= Math.floorDiv(highest, 2); y++) {
                    if (isFilled(columnX, y, columnZ)) {
                        bottoms.set(columnX, columnZ, y);
                        return;
                    }
                }
            });
        }
        return bottoms.get(x, z);
    }

    /** Whether any side of the block but the one below is open. */
    boolean isOpenAround(int x, int y, int z) {
        return !isPart(x, y + 1, z) || !isPart(x + 1, y, z) || !isPart(x - 1, y, z) || !isPart(x, y, z + 1) || !isPart(x, y, z - 1);
    }

    private BlockShape shapeAt(int x, int y, int z) {
        return isHouse(x, y, z) ? BlockShape.FULL : BlockCut.of(halves(x, y, z), !isPart(x, y + 1, z), !isPart(x, y - 1, z));
    }

    private boolean isSkin(int x, int y, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepY = -1; stepY <= 1; stepY++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    boolean corner = stepX != 0 && stepY != 0 && stepZ != 0;
                    if (!corner && !(isPart(x + stepX, y + stepY, z + stepZ) && shapeAt(x + stepX, y + stepY, z + stepZ) == BlockShape.FULL)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private int halves(int x, int y, int z) {
        return halves(layers, x, y, z);
    }

    private int halves(Int2ObjectOpenHashMap<BitSet> filled, int x, int y, int z) {
        int halves = 0;
        for (int up = 0; up < 2; up++) {
            BitSet layer = filled.get(2 * y + up);
            for (int south = 0; layer != null && south < 2; south++) {
                for (int east = 0; east < 2; east++) {
                    halves |= area.contains(x, area.minY(), z) && layer.get(index(2 * x + east, 2 * z + south)) ? BlockCut.bit(east, south, up) : 0;
                }
            }
        }
        return halves;
    }

    private void set(int east, int half, int south) {
        layers.computeIfAbsent(half, ignored -> new BitSet()).set(index(east, south));
        lowest = Math.min(lowest, half);
        highest = Math.max(highest, half);
    }

    private int index(int east, int south) {
        return (south - 2 * area.minZ()) * 2 * area.width() + east - 2 * area.minX();
    }
}
