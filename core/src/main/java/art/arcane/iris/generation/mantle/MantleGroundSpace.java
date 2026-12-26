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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.iris.structure.layout.GroundSpace;
import art.arcane.iris.world.storage.matter.CoveredObjects;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.MatterStructurePOI;

/** Writes ground works into the mantle, where digging out terrain takes a carve and everything above it belongs to objects. */
record MantleGroundSpace(MantleWriter writer, int minHeight) implements GroundSpace {
    private static final MatterCavern DUG = new MatterCavern(true, "", (byte) 3);

    @Override
    public NativeBlockState terrain(int x, int y, int z) {
        NativeBlockState state = writer.getTerrain(x, y - minHeight, z);
        return state == null || B.isAirOrFluid(state) ? null : state;
    }

    @Override
    public NativeBlockState uncarved(int x, int y, int z) {
        NativeBlockState state = writer.getUncarvedTerrain(x, y - minHeight, z);
        return state == null || B.isAirOrFluid(state) ? null : state;
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return writer.isCarved(x, y - minHeight, z) || writer.isLandCave(x, y - minHeight, z);
    }

    @Override
    public boolean isFlooded(int x, int y, int z) {
        MatterCavern cave = writer.getDataIfPresent(x, y - minHeight, z, MatterCavern.class);
        return cave != null && (cave.isWater() || cave.isLava());
    }

    @Override
    public void put(int x, int y, int z, NativeBlockState block) {
        removeObjectBlock(writer, x, y - minHeight, z);
        writer.clearData(x, y - minHeight, z, MatterCavern.class);
        writer.set(x, y - minHeight, z, block);
    }

    @Override
    public void dig(int x, int y, int z) {
        removeObjectBlock(writer, x, y - minHeight, z);
        writer.setForcedCarve(x, y - minHeight, z, DUG);
    }

    @Override
    public void clear(int x, int y, int z) {
        if (writer.getDataIfPresent(x, y - minHeight, z, NativeBlockState.class) != null) {
            removeObjectBlock(writer, x, y - minHeight, z);
        }
    }

    @Override
    public void finish(int x, int y, int z, GroundFinish finish) {
        writer.setData(x, y - minHeight, z, finish);
    }

    static void removeObjectBlock(MantleWriter writer, int x, int y, int z) {
        writer.clearBlock(x, y, z);
        writer.clearData(x, y, z, String.class);
        writer.clearData(x, y, z, CoveredObjects.class);
        writer.clearData(x, y, z, TreeBlockMaterial.class);
        writer.clearData(x, y, z, TileWrapper.class);
        writer.clearData(x, y, z, MatterStructurePOI.class);
        writer.clearData(x, y, z, MatterMarker.class);
    }
}
