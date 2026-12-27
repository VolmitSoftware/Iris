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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;

import java.util.function.Predicate;

/**
 * Where something may grow or lie in a worn object: nothing whole in a way or higher than what stood there, and no spawner
 * in the open.
 *
 * @param masonry   whether a block is of a wall, floor or roof rather than furniture, glass and the like
 * @param wholeTops the highest masonry of every column before anything fell
 * @param keptOpen  positions people walk through or look out of
 */
record RuinRoom(Long2ObjectMap<NativeBlockState> painted, Predicate<NativeBlockState> masonry, Long2IntMap wholeTops, LongSet keptOpen,
                int groundY) implements Decorator.Room {
    /** How far away something has to have stood as high as a drift that lies there. */
    private static final int DRIFT_REACH = 2;
    /** Something this close over a block, and over that many of the eight beside it, covers it. */
    private static final int COVER_HEIGHT = 5;
    private static final int COVERED_SIDES = 5;

    @Override
    public boolean takes(long key, NativeBlockState state, boolean used) {
        boolean whole = BlockForms.fillsBlock(state);
        if ((whole || used) && keptOpen.contains(key) || whole && PartCanvas.y(key) > stoodAround(key)) {
            return false;
        }
        return !BlockForms.nameOf(state).endsWith("spawner") || isCovered(key);
    }

    private int stoodAround(long key) {
        int highest = groundY;
        for (int stepX = -DRIFT_REACH; stepX <= DRIFT_REACH; stepX++) {
            for (int stepZ = -DRIFT_REACH; stepZ <= DRIFT_REACH; stepZ++) {
                highest = Math.max(highest, wholeTops.getOrDefault(PartCanvas.key(PartCanvas.x(key) + stepX, 0, PartCanvas.z(key) + stepZ), groundY));
            }
        }
        return highest;
    }

    private boolean isCovered(long key) {
        int sides = 0;
        for (int step = 0; step < 9; step++) {
            sides += step != 4 && isCovered(key, step % 3 - 1, step / 3 - 1) ? 1 : 0;
        }
        return sides >= COVERED_SIDES && isCovered(key, 0, 0);
    }

    private boolean isCovered(long key, int stepX, int stepZ) {
        for (int up = 1; up <= COVER_HEIGHT; up++) {
            NativeBlockState above = painted.get(PartCanvas.key(PartCanvas.x(key) + stepX, PartCanvas.y(key) + up, PartCanvas.z(key) + stepZ));
            if (above != null && masonry.test(above)) {
                return true;
            }
        }
        return false;
    }
}
