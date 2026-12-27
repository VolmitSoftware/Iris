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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;
import java.util.function.LongConsumer;

/** Finds what makes a trap or a hidden door work. A ruin keeps all of it, since a trap that has lost one part does nothing. */
final class WorkingParts {
    /** Name endings of what sets something off, and of what is set off or passes it on. */
    private static final List<String> TRIGGERS = List.of(":tripwire_hook", "_pressure_plate", ":lever", "_button");
    private static final List<String> WORKS = List.of(":dispenser", ":dropper", ":tnt", ":iron_door", ":piston", ":sticky_piston", ":redstone_wire");
    /** How far apart along every axis the two may be. */
    private static final int REACH = 2;

    private WorkingParts() {
    }

    static void spare(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted) {
        LongArrayList triggers = new LongArrayList();
        LongOpenHashSet works = new LongOpenHashSet();
        for (Long2ObjectMap.Entry<NativeBlockState> block : painted.long2ObjectEntrySet()) {
            String name = BlockForms.nameOf(block.getValue());
            if (name.endsWith(":tripwire")) {
                canvas.spare(block.getLongKey());
            } else if (endsWith(name, TRIGGERS)) {
                triggers.add(block.getLongKey());
            } else if (endsWith(name, WORKS)) {
                works.add(block.getLongKey());
            }
        }
        for (long trigger : triggers.toLongArray()) {
            LongArrayList reached = new LongArrayList();
            around(trigger, key -> {
                if (works.contains(key)) {
                    reached.add(key);
                }
            });
            NativeBlockState state = painted.get(trigger);
            if (reached.isEmpty() && !BlockForms.nameOf(state).endsWith(":tripwire_hook")) {
                continue;
            }
            reached.forEach(canvas::spare);
            canvas.spare(trigger);
            long wall = holder(trigger, state);
            if (painted.containsKey(wall)) {
                canvas.spare(wall);
            }
        }
    }

    /** What the trigger hangs on or lies on. */
    private static long holder(long key, NativeBlockState state) {
        String face = ProceduralBlocks.propertyValue(state, "face");
        BlockFace facing = Attachments.facing(state);
        if ("ceiling".equals(face)) {
            return Attachments.beside(key, BlockFace.UP);
        }
        return Attachments.beside(key, facing == null || "floor".equals(face) ? BlockFace.DOWN : facing.opposite());
    }

    private static void around(long key, LongConsumer beside) {
        for (int x = -REACH; x <= REACH; x++) {
            for (int y = -REACH; y <= REACH; y++) {
                for (int z = -REACH; z <= REACH; z++) {
                    beside.accept(PartCanvas.key(PartCanvas.x(key) + x, PartCanvas.y(key) + y, PartCanvas.z(key) + z));
                }
            }
        }
    }

    private static boolean endsWith(String name, List<String> endings) {
        return endings.stream().anyMatch(name::endsWith);
    }
}
