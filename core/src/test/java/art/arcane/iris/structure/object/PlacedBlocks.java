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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterMarker;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** A world of nothing but what an object wrote. */
final class PlacedBlocks implements IObjectPlacer {
    final Map<Cell, NativeBlockState> blocks = new HashMap<>();
    final Map<Cell, TileData> tiles = new HashMap<>();
    final Map<Cell, Map<Class<?>, Object>> values = new HashMap<>();
    int seaLevel = -1000;

    String key(Cell cell) {
        NativeBlockState state = blocks.get(cell);
        return state == null ? null : state.materialKey();
    }

    long count(String material) {
        return blocks.values().stream().filter(state -> material.equals(state.materialKey())).count();
    }

    Set<Cell> emptied() {
        return blocks.entrySet().stream().filter(entry -> entry.getValue().isAir()).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    Object datum(Cell cell, Class<?> type) {
        return values.getOrDefault(cell, Map.of()).get(type);
    }

    Map<Cell, String> loot() {
        Map<Cell, String> loot = new HashMap<>();
        values.forEach((cell, data) -> {
            StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode((String) data.get(String.class));
            if (marker != null && marker.loot() != null) {
                loot.put(cell, marker.loot());
            }
        });
        return loot;
    }

    Map<Cell, String> markers() {
        Map<Cell, String> markers = new HashMap<>();
        values.forEach((cell, data) -> {
            if (data.get(MatterMarker.class) instanceof MatterMarker marker) {
                markers.put(cell, marker.getTag());
            }
        });
        return markers;
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        blocks.put(new Cell(x, y, z), state);
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        return blocks.getOrDefault(new Cell(x, y, z), B.getState("minecraft:air"));
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
        tiles.put(new Cell(x, y, z), tile);
    }

    @Override
    public <T> void setData(int x, int y, int z, T value) {
        values.computeIfAbsent(new Cell(x, y, z), ignored -> new HashMap<>()).put(value.getClass(), value);
    }

    @Override
    public <T> T getData(int x, int y, int z, Class<T> type) {
        return type.cast(datum(new Cell(x, y, z), type));
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return 0;
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        return 0;
    }

    @Override
    public boolean isPreventingDecay() {
        return false;
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        return false;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return !get(x, y, z).isAir();
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return false;
    }

    @Override
    public int getFluidHeight() {
        return seaLevel;
    }

    @Override
    public boolean isDebugSmartBore() {
        return false;
    }

    @Override
    public Engine getEngine() {
        return null;
    }

    record Cell(int x, int y, int z) {
        static Cell of(IrisBlockVector vector) {
            return new Cell(vector.getBlockX(), vector.getBlockY(), vector.getBlockZ());
        }

        IrisBlockVector vector() {
            return new IrisBlockVector(x, y, z);
        }
    }
}
