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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/**
 * Writes ground works straight into a world that already has its terrain.
 *
 * @param land knows what the caves of that world took
 */
record PlacerGroundSpace(IObjectPlacer placer, LayoutTerrain land) implements GroundSpace {
    @Override
    public NativeBlockState terrain(int x, int y, int z) {
        NativeBlockState state = placer.getTerrain(x, y, z);
        return state == null || B.isAirOrFluid(state) ? null : state;
    }

    @Override
    public NativeBlockState uncarved(int x, int y, int z) {
        NativeBlockState state = terrain(x, y, z);
        return state == null ? land.carved(x, y, z) : state;
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return terrain(x, y, z) == null;
    }

    @Override
    public boolean isFlooded(int x, int y, int z) {
        return B.isFluid(placer.get(x, y, z));
    }

    @Override
    public void put(int x, int y, int z, NativeBlockState block) {
        if ("lower".equals(ProceduralBlocks.propertyValue(placer.get(x, y, z), "half"))) {
            placer.set(x, y + 1, z, B.getAirState());
        }
        placer.set(x, y, z, block);
    }

    @Override
    public void dig(int x, int y, int z) {
        put(x, y, z, B.getAirState());
    }

    @Override
    public void clear(int x, int y, int z) {
        if (terrain(x, y, z) != null) {
            dig(x, y, z);
        }
    }
}
