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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Where an object meets the ground, by column in world positions.
 *
 * @param level   the columns that have to be level: the ones it stands in and a few around them
 * @param covered the ones of those that nothing grows on
 * @param passing how high the ground may be where the object only passes over or under it
 * @param way     the columns that lead from its doors to the edge of the plot
 * @param soles   the lowest height it reaches in each column where it goes into the ground or rests on it
 */
public record PieceOutline(LongLinkedOpenHashSet level, LongOpenHashSet covered, Long2ObjectLinkedOpenHashMap<Range> passing, LongOpenHashSet way,
                           Long2IntOpenHashMap soles) {
    /** An object that needs nothing of the ground. */
    static final PieceOutline NONE = new PieceOutline(new LongLinkedOpenHashSet(), new LongOpenHashSet());
    /** How far around what stands in the ground it is level, in blocks. */
    private static final int MARGIN = 2;
    /** What comes closer to the ground than this needs it level as well, in blocks. */
    private static final int NEAR = 4;

    private PieceOutline(LongLinkedOpenHashSet level, LongOpenHashSet covered) {
        this(level, covered, new Long2ObjectLinkedOpenHashMap<>(), new LongOpenHashSet(), new Long2IntOpenHashMap());
    }

    /** Heights over the ground the object stands on, both included. */
    public record Range(int lowest, int highest) {
        private static final Range ANY = new Range(Integer.MIN_VALUE / 2, Integer.MAX_VALUE / 2);

        private Range beside(int block) {
            return block > 0 ? new Range(lowest, Math.min(highest, block - 1)) : new Range(Math.max(lowest, block + 1), highest);
        }

        private boolean isLevel() {
            return lowest > 1 - NEAR || highest < NEAR - 1;
        }

        /** Whether the object has something over the ground here. */
        boolean isUnderIt() {
            return highest < ANY.highest;
        }
    }

    /** The whole plot, for an object of which only the size is known. */
    static PieceOutline whole(LayoutBounds plot) {
        LongLinkedOpenHashSet columns = new LongLinkedOpenHashSet(plot.width() * plot.depth());
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                columns.add(GroundWorks.key(x, z));
            }
        }
        return new PieceOutline(columns, new LongOpenHashSet(columns));
    }

    /** @param stands the object at its place on ground of height 0 */
    static PieceOutline of(PlacedStructurePiece stands, LayoutBounds plot) {
        IrisObject object = stands.getObject();
        ObjectDetails details = object.getDetails();
        Long2ObjectLinkedOpenHashMap<Range> ranges = new Long2ObjectLinkedOpenHashMap<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        Long2IntOpenHashMap lowest = new Long2IntOpenHashMap();
        object.getBlocks().forEach((position, block) -> {
            if (!block.isAir()) {
                meet(position, stands.getY(), ranges, seen);
                if (stands.getY() + position.getBlockY() <= 1) {
                    lowest.mergeInt(GroundWorks.key(position.getBlockX(), position.getBlockZ()), stands.getY() + position.getBlockY(), Math::min);
                }
            }
        });
        if (details != null) {
            details.cleared().forEach(position -> meet(position, stands.getY(), ranges, seen));
        }
        PieceOutline outline = new PieceOutline(new LongLinkedOpenHashSet(), new LongOpenHashSet());
        lowest.forEach((key, height) -> outline.soles.put(turned(stands, GroundWorks.x(key), GroundWorks.z(key)), (int) height));
        ranges.forEach((key, range) -> {
            long column = turned(stands, GroundWorks.x(key), GroundWorks.z(key));
            if (!range.isLevel()) {
                outline.passing.put(column, range);
                return;
            }
            if (seen.contains(key)) {
                outline.covered.add(column);
            }
            outline.levelAround(column, plot);
        });
        outline.level.forEach((long column) -> outline.passing.remove(column));
        ObjectAnchor entrance = details == null ? null : details.anchor(ObjectAnchor.ENTRANCE);
        if (entrance != null) {
            IrisBlockVector way = stands.getRotation().rotate(new IrisBlockVector(entrance.facing().stepX(), 0, entrance.facing().stepZ()));
            long column = turned(stands, entrance.position().getBlockX(), entrance.position().getBlockZ());
            outline.levelBefore(GroundWorks.x(column), GroundWorks.z(column), way.getBlockX(), way.getBlockZ(), plot);
        }
        return outline;
    }

    /** The columns that have to be level whatever the land does: the ones it stands in, what lies between them and the ways to its doors. */
    LongLinkedOpenHashSet footing() {
        LongLinkedOpenHashSet footing = new LongLinkedOpenHashSet();
        level.forEach((long column) -> {
            if (covered.contains(column) || way.contains(column) || isInside(column)) {
                footing.add(column);
            }
        });
        return footing;
    }

    /** The rectangle around the {@link #footing()}, or around all that has to be level when that is empty. */
    LayoutBounds bounds() {
        LongLinkedOpenHashSet footing = footing();
        LayoutBounds bounds = null;
        for (LongIterator columns = (footing.isEmpty() ? level : footing).iterator(); columns.hasNext(); ) {
            long column = columns.nextLong();
            LayoutBounds here = new LayoutBounds(GroundWorks.x(column), GroundWorks.z(column), GroundWorks.x(column), GroundWorks.z(column));
            bounds = bounds == null ? here : bounds.union(here);
        }
        return bounds;
    }

    private boolean isInside(long column) {
        for (int alongX = -MARGIN; alongX <= MARGIN; alongX++) {
            for (int alongZ = -MARGIN; alongZ <= MARGIN; alongZ++) {
                if (isBeside(alongX, alongZ) && !level.contains(GroundWorks.key(GroundWorks.x(column) + alongX, GroundWorks.z(column) + alongZ))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether a column is one of the few around another, which leave out the corners. */
    private static boolean isBeside(int alongX, int alongZ) {
        return Math.abs(alongX) + Math.abs(alongZ) < 2 * MARGIN;
    }

    private static void meet(IrisBlockVector position, int y, Long2ObjectLinkedOpenHashMap<Range> ranges, LongOpenHashSet seen) {
        long column = GroundWorks.key(position.getBlockX(), position.getBlockZ());
        int height = y + position.getBlockY();
        ranges.put(column, ranges.getOrDefault(column, Range.ANY).beside(height));
        if (height >= 0) {
            seen.add(column);
        }
    }

    private void levelAround(long column, LayoutBounds plot) {
        for (int alongX = -MARGIN; alongX <= MARGIN; alongX++) {
            for (int alongZ = -MARGIN; alongZ <= MARGIN; alongZ++) {
                int x = GroundWorks.x(column) + alongX;
                int z = GroundWorks.z(column) + alongZ;
                if (isBeside(alongX, alongZ) && plot.contains(x, z)) {
                    level.add(GroundWorks.key(x, z));
                }
            }
        }
    }

    /** Levels the way from the first column outside a door to the edge of the plot, where the path to it begins. */
    void levelBefore(int x, int z, int stepX, int stepZ, LayoutBounds plot) {
        for (int ahead = 0; plot.contains(x + ahead * stepX, z + ahead * stepZ); ahead++) {
            levelAround(GroundWorks.key(x + ahead * stepX, z + ahead * stepZ), plot);
            way.add(GroundWorks.key(x + ahead * stepX, z + ahead * stepZ));
        }
        for (int ahead = 1; ahead <= PieceBaker.DOORWAY; ahead++) {
            covered.add(GroundWorks.key(x + ahead * stepX, z + ahead * stepZ));
        }
        level.forEach((long column) -> passing.remove(column));
    }

    private static long turned(PlacedStructurePiece stands, int x, int z) {
        IrisBlockVector turned = stands.getRotation().rotate(new IrisBlockVector(x, 0, z));
        return GroundWorks.key(stands.getX() + turned.getBlockX(), stands.getZ() + turned.getBlockZ());
    }
}
