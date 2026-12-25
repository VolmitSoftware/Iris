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

package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.BitSet;
import java.util.IdentityHashMap;

final class CaveFluidSupportPlan {
    private final IdentityHashMap<MatterCavern, FluidCandidateGroup> groups = new IdentityHashMap<>();

    void add(int localX, int y, int localZ, MatterCavern fluid, MatterCavern air) {
        FluidCandidateGroup group = groups.computeIfAbsent(fluid, key -> new FluidCandidateGroup(fluid, air));
        int columnIndex = PowerOfTwoCoordinates.packLocal16(localX, localZ);
        group.positions.set((y << 8) | columnIndex);
    }

    void resolve(CaveCellSink cells) {
        for (FluidCandidateGroup group : groups.values()) {
            for (int position = group.positions.nextSetBit(0); position >= 0; position = group.positions.nextSetBit(position + 1)) {
                int y = position >>> 8;
                int columnIndex = position & 255;
                int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
                int localZ = columnIndex & 15;
                if (group.fluid.equals(cells.cell(localX, y, localZ)) && !hasCupSupport(cells, localX, y, localZ)) {
                    cells.set(localX, y, localZ, group.air);
                }
            }
        }
        groups.clear();
    }

    private static boolean hasCupSupport(CaveCellSink cells, int localX, int y, int localZ) {
        if (localX <= 0 || localX >= 15 || localZ <= 0 || localZ >= 15
                || y <= 1 || cells.isOpen(localX, y - 1, localZ)
                || cells.isOpen(localX, y - 2, localZ)) {
            return false;
        }

        int support = 0;
        if (!cells.isOpen(localX + 1, y, localZ)) {
            support++;
        }
        if (!cells.isOpen(localX - 1, y, localZ)) {
            support++;
        }
        if (!cells.isOpen(localX, y, localZ + 1)) {
            support++;
        }
        if (!cells.isOpen(localX, y, localZ - 1)) {
            support++;
        }
        if (!cells.isOpen(localX, y + 1, localZ)) {
            support++;
        }
        return support >= 4;
    }

    private static final class FluidCandidateGroup {
        private final MatterCavern fluid;
        private final MatterCavern air;
        private final BitSet positions = new BitSet();

        private FluidCandidateGroup(MatterCavern fluid, MatterCavern air) {
            this.fluid = fluid;
            this.air = air;
        }
    }
}
