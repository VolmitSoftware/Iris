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
import art.arcane.iris.generation.mantle.RecordedChunks.Cell;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The logs, leaves and other solid plants above loaded ground that no object recorded, such as the beams of a generated
 * house or a tree a player grew. What a structure cuts off from the ground goes with it. Heights are world y.
 */
public final class LooseWood {
    private final WoodMaterials materials = new WoodMaterials();
    private final Long2ObjectOpenHashMap<Cell> blocks = new Long2ObjectOpenHashMap<>();
    private final List<Cell> falling = new ArrayList<>();

    /** May be called from the threads of several chunks. */
    public void add(int x, int y, int z, NativeBlockState state) {
        Cell cell = new Cell(x, y, z, TreeBlockMaterial.of(state));
        synchronized (blocks) {
            blocks.put(RecordedChunks.cellKey(x, y, z), cell);
        }
    }

    /** Finds what hangs in the air once the cleared blocks are gone. */
    public void cut(Consumer<GroundWorks.ClearedVisitor> clearing, LayoutTerrain ground) {
        if (blocks.isEmpty()) {
            return;
        }
        LongOpenHashSet cleared = new LongOpenHashSet();
        clearing.accept((x, z, from, to) -> {
            for (int y = from; y <= to; y++) {
                cleared.add(RecordedChunks.cellKey(x, y, z));
            }
        });
        Predicate<Cell> atCut = cell -> RecordedObjects.touches(cell, (x, y, z) -> cleared.contains(RecordedChunks.cellKey(x, y, z)));
        Predicate<Cell> onLand = cell -> RecordedObjects.touches(cell, (x, y, z) -> y <= ground.ground(x, z)
                && !cleared.contains(RecordedChunks.cellKey(x, y, z)));
        Long2ObjectOpenHashMap<Cell> left = new Long2ObjectOpenHashMap<>(blocks);
        left.keySet().removeAll(cleared);
        for (Cell end : left.values().stream().filter(atCut).sorted(RecordedObjects.UPWARDS).toList()) {
            if (left.remove(RecordedChunks.cellKey(end.x(), end.y(), end.z())) == null) {
                continue;
            }
            List<Cell> part = RecordedObjects.flood(end, left);
            if (!RecordedLimbs.stands(part, materials, onLand)) {
                falling.addAll(part);
                continue;
            }
            RecordedLimbs limbs = RecordedLimbs.of(part, materials, onLand);
            if (limbs != null) {
                falling.addAll(limbs.cut(atCut).cells());
            }
        }
    }

    public void remove(IObjectPlacer world) {
        for (Cell cell : falling) {
            if (RecordedObjects.stands(world, cell)) {
                RecordedObjects.replace(world, cell, B.getAirState());
            }
        }
    }
}
