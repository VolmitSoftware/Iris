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

package art.arcane.iris.probe;

import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The blocks of one chunk as vertical runs of one state, {@code state << 16 | y}. Every column starts with a run at 0,
 * local X then Z. State 0 is null, where nothing was written.
 */
record StudioColumns(NativeBlockState[] states, int[] runs) {
    private static final int INITIAL_RUNS = 256 * 16;
    private static final String AIR = "minecraft:air";

    static StudioColumns of(SectionBuffer blocks) {
        int height = blocks.getHeight();
        int[] runs = new int[INITIAL_RUNS];
        int next = 0;
        for (int column = 0; column < 256; column++) {
            int x = column >> 4;
            int z = column & 15;
            int cell = z << 4 | x;
            int top = blocks.highestStoredY(x, z);
            int last = -1;
            if (next + top + 2 > runs.length) {
                runs = Arrays.copyOf(runs, Math.max(runs.length * 2, next + top + 2));
            }
            for (int y = 0; y <= top; y++) {
                short[] section = blocks.section(y >> 4);
                int state = section == null ? 0 : section[(y & 15) << 8 | cell] & 65535;
                if (state != last) {
                    runs[next++] = state << 16 | y;
                    last = state;
                }
                if (section == null) {
                    y |= 15;
                }
            }
            if (last != 0 && top + 1 < height) {
                runs[next++] = top + 1;
            }
        }
        return new StudioColumns(blocks.palette(), Arrays.copyOf(runs, next));
    }

    /** Writes the chunk again. {@code blocks} is still empty. */
    void restore(SectionBuffer blocks) {
        int height = blocks.getHeight();
        int column = -1;
        for (int i = 0; i < runs.length; i++) {
            int y = runs[i] & 65535;
            if (y == 0) {
                column++;
            }
            int end = i + 1 < runs.length ? runs[i + 1] & 65535 : 0;
            blocks.fillColumnRun(column >> 4, column & 15, y, (end == 0 ? height : end) - 1, states[runs[i] >>> 16]);
        }
    }

    /** The same runs with the names of the states, which several states can share. */
    StudioRegion.Tile named() {
        int[] ids = new int[states.length];
        Map<String, Integer> names = new LinkedHashMap<>();
        for (int i = 0; i < states.length; i++) {
            ids[i] = names.computeIfAbsent(states[i] == null ? AIR : states[i].key(), name -> names.size());
        }
        int[] named = new int[runs.length];
        int next = 0;
        int last = -1;
        for (int run : runs) {
            int id = ids[run >>> 16];
            if ((run & 65535) != 0 && id == last) {
                continue;
            }
            named[next++] = id << 16 | run & 65535;
            last = id;
        }
        return new StudioRegion.Tile(names.keySet().toArray(String[]::new), Arrays.copyOf(named, next));
    }
}
