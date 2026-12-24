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
package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the whole block, slab or stairs that comes closest to what a shape fills of one block. What it fills is a set of
 * eight half blocks: bit 0 is east, bit 1 south and bit 2 up.
 */
final class BlockCut {
    static final int ALL = 0xFF;
    private static final int LOWER = 0x0F;
    private static final int UPPER = 0xF0;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final BlockShape[] OPEN_ABOVE = table(true, false);
    private static final BlockShape[] OPEN_BELOW = table(false, true);
    private static final BlockShape[] OPEN_BOTH_WAYS = table(true, true);

    private record Option(BlockShape shape, int halves) {
    }

    private BlockCut() {
    }

    static int bit(int east, int south, int up) {
        return 1 << (east | south << 1 | up << 2);
    }

    /** The cut for a block with nothing above it, below it or both. One with a block on either side stays whole. */
    static BlockShape of(int halves, boolean openAbove, boolean openBelow) {
        if (!openAbove && !openBelow) {
            return BlockShape.FULL;
        }
        return (openAbove ? openBelow ? OPEN_BOTH_WAYS : OPEN_ABOVE : OPEN_BELOW)[halves];
    }

    private static BlockShape[] table(boolean openAbove, boolean openBelow) {
        List<Option> options = new ArrayList<>();
        if (openAbove) {
            addCuts(options, false);
        }
        if (openBelow) {
            addCuts(options, true);
        }
        options.add(new Option(BlockShape.FULL, ALL));
        BlockShape[] table = new BlockShape[ALL + 1];
        for (int halves = 0; halves <= ALL; halves++) {
            Option best = options.getFirst();
            for (Option option : options) {
                if (Integer.bitCount(option.halves() ^ halves) < Integer.bitCount(best.halves() ^ halves)) {
                    best = option;
                }
            }
            table[halves] = best.shape();
        }
        return table;
    }

    private static void addCuts(List<Option> options, boolean upper) {
        int whole = upper ? UPPER : LOWER;
        for (BlockFace side : SIDES) {
            options.add(option(BlockShape.facing(BlockForm.STAIRS, side), whole | half(side, upper), upper));
        }
        options.add(option(BlockShape.of(BlockForm.SLAB), whole, upper));
        for (BlockFace side : SIDES) {
            int corner = half(side, upper) & half(side.turned(3), upper);
            options.add(option(BlockShape.facing(BlockForm.STAIRS, side).with("shape", "outer_left"), whole | corner, upper));
        }
        for (BlockFace side : SIDES) {
            int corner = half(side, upper) | half(side.turned(3), upper);
            options.add(option(BlockShape.facing(BlockForm.STAIRS, side).with("shape", "inner_left"), whole | corner, upper));
        }
    }

    private static Option option(BlockShape shape, int halves, boolean upper) {
        return new Option(upper ? shape.onUpperHalf() : shape, halves);
    }

    /** The two half blocks toward {@code side} in the half that stairs leave open. */
    private static int half(BlockFace side, boolean upper) {
        int up = upper ? 0 : 1;
        return switch (side) {
            case NORTH -> bit(0, 0, up) | bit(1, 0, up);
            case SOUTH -> bit(0, 1, up) | bit(1, 1, up);
            case EAST -> bit(1, 0, up) | bit(1, 1, up);
            default -> bit(0, 0, up) | bit(0, 1, up);
        };
    }
}
