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

import java.util.ArrayList;
import java.util.List;

/** The last blocks of a tip that is one block thick: a way of blocks that meet by their sides, rounded where it turns. */
final class RoofTip {
    private static final int LONGEST_POINT = 4;

    private final List<int[]> way = new ArrayList<>();

    /** Goes on to a block. Going up it rises first, and going down it moves aside first, so nothing is left without a block under or beside it. */
    void to(int x, int y, int z) {
        if (way.isEmpty()) {
            way.add(new int[]{x, y, z});
            return;
        }
        int[] to = {x, y, z};
        int[] at = way.getLast().clone();
        for (int axis : y > at[1] ? new int[]{1, 0, 2} : new int[]{0, 2, 1}) {
            while (at[axis] != to[axis]) {
                at[axis] += Integer.signum(to[axis] - at[axis]);
                way.add(at.clone());
            }
        }
    }

    /** How many blocks at its end are only as thick as a post: up to half of what stands or hangs straight. */
    private int thin() {
        int straight = 0;
        for (int index = way.size() - 1; index > 0 && from(way.get(index - 1), way.get(index)).stepY() != 0; index--) {
            straight++;
        }
        return Math.clamp(straight / 2, 1, LONGEST_POINT);
    }

    /** Fills all but the last blocks, which {@link #draw} cuts to a point. */
    void fill(RoofVolume volume) {
        for (int index = 0; index < way.size() - thin(); index++) {
            int[] at = way.get(index);
            BlockFace came = index == 0 ? BlockFace.UP : from(way.get(index - 1), at);
            BlockFace goes = from(at, way.get(index + 1));
            for (int half = 0; half < 8; half++) {
                if (!isOutsideOfTurn(came, goes, half)) {
                    volume.fillHalf(2 * at[0] + (half & 1), 2 * at[1] + (half >> 2), 2 * at[2] + (half >> 1 & 1));
                }
            }
        }
    }

    /**
     * Draws the last blocks and the post on them.
     *
     * @param post how many blocks of the role finial go on from the tip
     * @return the height of the highest block
     */
    int draw(Mason mason, RoofDrawing.Taken taken, int post) {
        if (way.isEmpty()) {
            return Integer.MIN_VALUE;
        }
        int[] last = way.getLast();
        BlockFace came = way.size() < 2 ? BlockFace.UP : from(way.get(way.size() - 2), last);
        BlockFace on = came == BlockFace.DOWN ? BlockFace.DOWN : BlockFace.UP;
        int thin = thin();
        boolean pointed = (post <= 0 || thin > 1) && came.stepY() != 0;
        BlockShape point = pointed ? BlockShape.facing(BlockForm.WALL, on) : post > 0 ? BlockShape.FULL : BlockShape.facing(BlockForm.STAIRS, came.opposite());
        for (int[] at : way.subList(way.size() - thin, way.size())) {
            if (!taken.at(at[0], at[1], at[2])) {
                mason.put(at[0], at[1], at[2], BuildRole.ROOF, point);
            }
        }
        for (int step = 1; step <= post; step++) {
            mason.put(last[0], last[1] + step * on.stepY(), last[2], BuildRole.FINIAL, BlockShape.facing(BlockForm.WALL, on));
        }
        return Math.max(last[1], last[1] + Math.max(0, post) * on.stepY());
    }

    /** Whether a half block lies on the outside of the turn from the way it came to the way it goes. */
    private static boolean isOutsideOfTurn(BlockFace came, BlockFace goes, int half) {
        boolean turnsAside = came.stepY() != 0 && goes.stepY() == 0;
        boolean turnsUpright = came.stepY() == 0 && goes.stepY() != 0;
        if (!turnsAside && !turnsUpright) {
            return false;
        }
        int up = (half >> 2) * 2 - 1;
        int along = turnsAside ? -side(goes, half) : side(came, half);
        return along > 0 && up == (turnsAside ? came.stepY() : -goes.stepY());
    }

    /** 1 for the half blocks on the side of the block toward {@code face}, -1 for the others. */
    private static int side(BlockFace face, int half) {
        int east = (half & 1) * 2 - 1;
        int south = (half >> 1 & 1) * 2 - 1;
        return east * face.stepX() + south * face.stepZ();
    }

    private static BlockFace from(int[] block, int[] next) {
        for (BlockFace face : BlockFace.values()) {
            if (next[0] - block[0] == face.stepX() && next[1] - block[1] == face.stepY() && next[2] - block[2] == face.stepZ()) {
                return face;
            }
        }
        throw new IllegalArgumentException("The blocks of a tip do not meet");
    }
}
