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

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The ground a layout is planned on, known from the seed alone, before any chunk of it exists. Heights are world y. */
public interface LayoutTerrain {
    /** What {@link #waterSurface} returns where the ground is dry. */
    int DRY = Integer.MIN_VALUE;
    /** How many solid blocks a floor takes to hold over a cave. */
    int ROOF = 3;
    /** The deepest hole anything is planned over. */
    int MAX_HOLE = 4;
    /** Blocks between two columns whose biome is looked up. */
    int BIOME_STEP = 4;
    /** How much rock is left between what is dug and a cave room of the pack. */
    int SHELL = 2;

    /** The highest solid ground block of the column, below any water. */
    int ground(int x, int z);

    /** The highest water block standing over the column's ground, or {@link #DRY}. */
    int waterSurface(int x, int z);

    /** The lowest and highest y blocks may be placed at. */
    int minY();

    int maxY();

    /** The height caves are filled with lava up to, or {@link #DRY}. */
    default int lavaSurface() {
        return DRY;
    }

    default boolean isWater(int x, int z) {
        return waterSurface(x, z) != DRY;
    }

    /** Whether the land at the column has a biome this kind of structure is placed in. */
    default boolean suits(int x, int z) {
        return true;
    }

    /** Whether the structure may stand on ground of this height. */
    default boolean allows(int ground) {
        return true;
    }

    /** Whether a structure on land that suits it may reach over the column. */
    default boolean suitsEdge(int x, int z) {
        return suits(x, z);
    }

    /** Whether all of the land does. Biomes are wide, so only some of the columns are looked up. */
    default boolean suits(LayoutBounds columns) {
        for (int x = columns.minX(); x < columns.maxX() + BIOME_STEP; x += BIOME_STEP) {
            for (int z = columns.minZ(); z < columns.maxZ() + BIOME_STEP; z += BIOME_STEP) {
                if (!suits(Math.min(x, columns.maxX()), Math.min(z, columns.maxZ()))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** What is wrong with land that does not suit the structure. */
    default LayoutRefusal objection(LayoutBounds columns) {
        return LayoutRefusal.WRONG_BIOME;
    }

    /** How many open blocks lie right under a floor at height {@code y}, where a cave or grotto comes within {@link #ROOF} of it; 0 on firm ground. */
    default int hole(int x, int y, int z) {
        return 0;
    }

    /** Whether a cave or grotto comes out at the column, so that its ground is missing. */
    default boolean isMouth(int x, int z) {
        return false;
    }

    /** The land a cave took at a mouth of a world that only shows the hole; null anywhere else. */
    default @Nullable NativeBlockState carved(int x, int y, int z) {
        return null;
    }

    /** Says that the caves under these columns, by {@link GroundWorks#key}, are asked for next, so that they can be worked out together. */
    default void expectCaves(LongCollection columns) {
    }

    /** Says the same of every column in the areas. */
    default void expectCavesUnder(List<LayoutBounds> areas) {
        LongArrayList columns = new LongArrayList();
        for (LayoutBounds area : areas) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    columns.add(GroundWorks.key(x, z));
                }
            }
        }
        expectCaves(columns);
    }

    /** Whether a cave room the pack plans has some of the blocks. It keeps them, whatever is built there. */
    default boolean isTaken(LayoutBounds columns, int minY, int maxY) {
        return false;
    }

    /** Whether {@link #isCave} knows the caves. Land that is only a sample or a guess leaves them out. */
    default boolean showsCaves() {
        return false;
    }

    /** Whether a cave or grotto has the block, however deep it lies. */
    default boolean isCave(int x, int y, int z) {
        return false;
    }

    /** Whether some of the box is overwritten whatever is built there: by a water cave and its walls, or a way through a cave room. */
    default boolean isKept(LayoutBox box) {
        return false;
    }

    /** Whether a cave room the pack plans takes some of the box or leaves less rock than {@link #SHELL} around it. */
    default boolean isNearCaveRoom(LayoutBox box) {
        return isTaken(box.columns().grown(SHELL), Math.max(minY(), box.minY() - SHELL), Math.min(maxY(), box.maxY() + SHELL));
    }

    /** Whether some of the columns lie over a hole too deep to fill, when they are floored at {@code y}. */
    default boolean isHollow(LayoutBounds columns, int y) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (hole(x, y, z) > MAX_HOLE) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How many blocks the ground rises or falls per block around the column, measured over {@code reach} blocks each way. */
    default double slope(int x, int z, int reach) {
        double east = (ground(x + reach, z) - ground(x - reach, z)) / (2D * reach);
        double south = (ground(x, z + reach) - ground(x, z - reach)) / (2D * reach);
        return Math.hypot(east, south);
    }
}
