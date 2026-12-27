/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.chunk.ColumnReadHunk;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

/** Which blocks of one column are solid, read from the bottom up in stretches of 64 when they are asked for. */
final class SolidColumn {
    private static final int ROWS = Long.SIZE;

    private final Hunk<NativeBlockState> output;
    private final NativeBlockState[] states = new NativeBlockState[ROWS];
    private NativeBlockState lastState;
    private boolean lastIsSolid;
    private int x;
    private int z;
    private int top;
    private CarveColumnMask passed;
    /** The rows that are read, and which of them are solid from the lowest bit up. */
    private int from;
    private int to;
    private long solid;

    SolidColumn(Hunk<NativeBlockState> output) {
        this.output = output;
    }

    /** @param passed takes the solid blocks that the search passes; null to leave them */
    void begin(int x, int z, int top, CarveColumnMask passed) {
        this.x = x;
        this.z = z;
        this.passed = passed;
        changed(top);
    }

    /** Call after a write to the column. */
    void changed(int top) {
        this.top = top;
        from = 0;
        to = -1;
    }

    /** The lowest block at {@code y} or above it that is not solid and lies on a solid one, or one above the top. */
    int nextOpening(int y) {
        while (y <= top) {
            if (y - 1 < from || y > to) {
                read(y - 1);
            }
            long openings = ~solid & (solid << 1) & rowsFrom(y);
            int opening = openings == 0L ? to + 1 : from + Long.numberOfTrailingZeros(openings);
            if (passed != null) {
                long below = opening - from == ROWS ? -1L : (1L << (opening - from)) - 1L;
                passed.add(from, solid & rowsFrom(y) & below);
            }
            if (openings != 0L) {
                return opening;
            }
            y = opening;
        }
        return top + 1;
    }

    /** The lowest solid block at {@code y} or above it, or one above the top. */
    int nextSolid(int y) {
        while (y <= top) {
            if (y < from || y > to) {
                read(y);
            }
            long found = solid & rowsFrom(y);
            if (found != 0L) {
                int next = from + Long.numberOfTrailingZeros(found);
                if (passed != null) {
                    passed.add(next);
                }
                return next;
            }
            y = to + 1;
        }
        return top + 1;
    }

    /** The rows that are read from {@code y} up. */
    private long rowsFrom(int y) {
        return (-1L << (y - from)) & (-1L >>> (ROWS - 1 - (to - from)));
    }

    private void read(int y) {
        from = y;
        to = Math.min(top, y + ROWS - 1);
        ColumnReadHunk.readColumn(output, x, z, from, to, states, 0);
        long read = 0L;
        for (int row = 0; row <= to - from; row++) {
            NativeBlockState state = states[row];
            if (state != lastState) {
                lastState = state;
                lastIsSolid = B.isSolid(state);
            }
            read |= (lastIsSolid ? 1L : 0L) << row;
        }
        solid = read;
    }
}
