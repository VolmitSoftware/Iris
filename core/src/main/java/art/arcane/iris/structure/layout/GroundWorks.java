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

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The columns a layout shapes and what it raises on them. Later writes win, so a plan lays terraces first, then roads, then
 * the pads of buildings.
 */
public final class GroundWorks {
    private final Long2ObjectLinkedOpenHashMap<GroundColumn> columns = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectLinkedOpenHashMap<List<GroundRun>> runs = new Long2ObjectLinkedOpenHashMap<>();
    private final LongLinkedOpenHashSet kept = new LongLinkedOpenHashSet();

    public void set(int x, int z, GroundColumn column) {
        columns.put(key(x, z), column);
    }

    /** The column's works; null when it is left alone. */
    public GroundColumn at(int x, int z) {
        return columns.get(key(x, z));
    }

    /** Stands blocks on the column, over the ones it already has. */
    public void raise(int x, int z, GroundRun run) {
        runs.computeIfAbsent(key(x, z), key -> new ArrayList<>(4)).add(run);
    }

    /** What stands on the column, in the order it was raised; empty when nothing does. */
    public List<GroundRun> raised(int x, int z) {
        List<GroundRun> raised = runs.get(key(x, z));
        return raised == null ? List.of() : raised;
    }

    /** Every column something stands on, in the order it was first raised on. */
    public void forEachRaised(BiConsumer<Long, List<GroundRun>> visitor) {
        for (Long2ObjectMap.Entry<List<GroundRun>> entry : runs.long2ObjectEntrySet()) {
            visitor.accept(entry.getLongKey(), entry.getValue());
        }
    }

    public int size() {
        return columns.size();
    }

    /** Every column in the order it was first set, its key read with {@link #x} and {@link #z}. */
    public void forEach(BiConsumer<Long, GroundColumn> visitor) {
        for (Long2ObjectMap.Entry<GroundColumn> entry : columns.long2ObjectEntrySet()) {
            visitor.accept(entry.getLongKey(), entry.getValue());
        }
    }

    /** Keeps the land beside the shaped columns free of plants that hurt, up to {@code reach} blocks away and inside the bounds. */
    public void keepAround(int reach, LayoutBounds bounds) {
        LongLinkedOpenHashSet row = new LongLinkedOpenHashSet(columns.size() * 2);
        columns.keySet().forEach((long key) -> {
            for (int x = Math.max(bounds.minX(), x(key) - reach); x <= Math.min(bounds.maxX(), x(key) + reach); x++) {
                row.add(key(x, z(key)));
            }
        });
        row.forEach((long key) -> {
            for (int z = Math.max(bounds.minZ(), z(key) - reach); z <= Math.min(bounds.maxZ(), z(key) + reach); z++) {
                long beside = key(x(key), z);
                if (!columns.containsKey(beside)) {
                    kept.add(beside);
                }
            }
        });
    }

    /** Every column kept beside the shaped ones. The height is near the ground, not exactly on it. */
    public void forEachKept(KeptVisitor visitor) {
        if (kept.isEmpty()) {
            return;
        }
        int y = columns.get(columns.firstLongKey()).y();
        kept.forEach((long key) -> visitor.visit(x(key), y, z(key)));
    }

    /** The blocks that have to be free of trees and objects before the works are written, column by column. */
    public void forEachCleared(LayoutTerrain terrain, ClearedVisitor visitor) {
        forEach((key, column) -> {
            int ground = terrain.ground(x(key), z(key));
            int bottom = column.kind() == GroundColumn.Kind.DECK ? column.y() : Math.min(ground, column.y()) + 1;
            int top = Math.max(column.y() + column.headroom(), column.y() == ground ? ground : Math.max(ground, column.y()) + 1);
            visitor.visit(x(key), z(key), Math.max(bottom, terrain.minY()), Math.min(top, terrain.maxY()));
        });
        forEachRaised((key, raised) -> raised.forEach(run ->
                visitor.visit(x(key), z(key), Math.max(run.from(), terrain.minY()), Math.min(run.to(), terrain.maxY()))));
    }

    public GroundWorks copy() {
        GroundWorks copy = new GroundWorks();
        copy.columns.putAll(columns);
        copy.kept.addAll(kept);
        forEachRaised((key, raised) -> copy.runs.put(key.longValue(), new ArrayList<>(raised)));
        return copy;
    }

    public static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    public static int x(long key) {
        return (int) (key >> 32);
    }

    public static int z(long key) {
        return (int) key;
    }

    @FunctionalInterface
    public interface KeptVisitor {
        void visit(int x, int y, int z);
    }

    @FunctionalInterface
    public interface ClearedVisitor {
        /** @param to the highest block, lower than {@code from} when there is none */
        void visit(int x, int z, int from, int to);
    }
}
