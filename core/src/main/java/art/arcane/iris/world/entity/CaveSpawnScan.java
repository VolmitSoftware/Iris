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
 */package art.arcane.iris.world.entity;

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.volmlib.util.math.RNG;

/**
 * Looks for a cave spot in a chunk when no cave markers are at hand: a few random columns, each walked downward
 * from a random height below the floor, wrapping round to the top.
 */
public final class CaveSpawnScan {
    private static final int COLUMN_ATTEMPTS = 8;
    private static final int VERTICAL_SAMPLES = 128;
    private static final int TOP_CLEARANCE_BLOCKS = 3;

    private CaveSpawnScan() {
    }

    /**
     * The world as the scan sees it, in world coordinates.
     */
    public interface Columns {
        int minHeight();

        int maxHeight();

        /**
         * The y of the highest block of the column, ignoring fluids.
         */
        int floorHeight(int x, int z);

        /**
         * Whether an entity can be placed at this block.
         */
        boolean fits(int x, int y, int z);
    }

    public static IrisPosition find(int chunkX, int chunkZ, RNG rng, Columns columns) {
        int minimumY = columns.minHeight() + 1;
        for (int attempt = 0; attempt < COLUMN_ATTEMPTS; attempt++) {
            int x = (chunkX << 4) + rng.i(1, 15);
            int z = (chunkZ << 4) + rng.i(1, 15);
            int maximumY = Math.min(columns.maxHeight() - TOP_CLEARANCE_BLOCKS, columns.floorHeight(x, z) - 1);
            if (maximumY < minimumY) {
                continue;
            }
            int span = maximumY - minimumY + 1;
            int startY = LootResolver.inclusive(rng, minimumY, maximumY);
            for (int sample = 0; sample < Math.min(span, VERTICAL_SAMPLES); sample++) {
                int y = minimumY + Math.floorMod(startY - minimumY - sample, span);
                if (columns.fits(x, y, z)) {
                    return new IrisPosition(x, y, z);
                }
            }
        }
        return null;
    }
}
