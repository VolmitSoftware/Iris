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

import java.util.List;

/** Which blocks need something to hold on to: without it the game drops them as soon as a block next to them changes. */
public final class Fastening {
    /** Name endings of blocks that hold on to a whole side. */
    private static final List<String> FASTENED = List.of(":vine", "_vines", "_vines_plant", "_lichen", "_vein", "resin_clump", "hanging_moss", "hanging_roots",
            "shelf_mushroom", "_bud", "_cluster", "torch", "ladder", "_button", "lever", "_wall_sign", ":bell", "lantern", "candle");
    private static final List<String> FULL_LANTERNS = List.of(":sea_lantern", ":jack_o_lantern");
    /** Those of them that leaves carry as well. */
    private static final List<String> CLIMBING = List.of(":vine", "_lichen", "_vein", "resin_clump", "hanging_moss");
    /** Those of them that only need the middle of what is under or over them, and what else has one. */
    private static final List<String> STANDING = List.of("torch", "lantern", "candle", ":bell");
    private static final List<String> POSTS = List.of("_fence", "_wall", "_pane", "_bars", "chain", "_rod");

    private Fastening() {
    }

    /** Whether {@code support} carries the block on this side of it. */
    public static boolean holds(NativeBlockState state, NativeBlockState support, BlockFace side) {
        String name = BlockForms.nameOf(state);
        if (!endsWith(name, FASTENED) || endsWith(name, FULL_LANTERNS) || BlockForms.isWholeToward(support, side)) {
            return true;
        }
        String carrier = BlockForms.nameOf(support);
        if (carrier.endsWith("_leaves")) {
            return endsWith(name, CLIMBING);
        }
        String axis = ProceduralBlocks.propertyValue(support, "axis");
        return side.stepY() != 0 && endsWith(name, STANDING) && endsWith(carrier, POSTS) && (axis == null || axis.equals("y"));
    }

    private static boolean endsWith(String name, List<String> endings) {
        return endings.stream().anyMatch(name::endsWith);
    }
}
