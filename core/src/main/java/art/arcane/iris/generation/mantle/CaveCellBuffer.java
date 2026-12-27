/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.volmlib.util.hunk.bits.DataContainer;
import art.arcane.volmlib.util.hunk.storage.PaletteOrHunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.Arrays;

/**
 * Collects the blocks that a cave carves out of one chunk, which {@link #flush} writes into the mantle section by section.
 * Until then only this sink knows them.
 */
final class CaveCellBuffer implements CaveCellSink {
    private static final int SECTION_BLOCKS = 16;
    private static final int SECTION_WORDS = SECTION_BLOCKS * SECTION_BLOCKS * SECTION_BLOCKS / Long.SIZE;

    private final MantleChunk<Matter> chunk;
    private final MantleCaveCellSink carvedBefore;
    private final Section[] sections;

    CaveCellBuffer(MantleChunk<Matter> chunk, int worldHeight) {
        this.chunk = chunk;
        this.carvedBefore = new MantleCaveCellSink(chunk, worldHeight);
        this.sections = new Section[PowerOfTwoCoordinates.ceilDivPow2(worldHeight, 4)];
    }

    @Override
    public void set(int localX, int y, int localZ, MatterCavern cell) {
        Section section = sections[y >> 4];
        if (section == null) {
            section = new Section();
            sections[y >> 4] = section;
        }
        section.set(position(localX, y, localZ), cell);
    }

    @Override
    public MatterCavern cell(int localX, int y, int localZ) {
        Section section = sections[y >> 4];
        MatterCavern cell = section == null ? null : section.cell(position(localX, y, localZ));
        return cell == null ? carvedBefore.cell(localX, y, localZ) : cell;
    }

    @Override
    public void fill(int localX, int y, int localZ) {
        Section section = sections[y >> 4];
        if (section != null) {
            section.clear(position(localX, y, localZ));
        }
        carvedBefore.fill(localX, y, localZ);
    }

    void flush() {
        for (int index = 0; index < sections.length; index++) {
            Section section = sections[index];
            if (section == null) {
                continue;
            }
            MatterSlice<MatterCavern> slice = chunk.getOrCreate(index).slice(MatterCavern.class);
            section.writeInto(((PaletteOrHunk<MatterCavern>) slice).palette());
            sections[index] = null;
        }
    }

    private static int position(int localX, int y, int localZ) {
        return (localZ << 8) | ((y & (SECTION_BLOCKS - 1)) << 4) | localX;
    }

    /** The few contents of a section, each with a bit for every block that holds it. */
    private static final class Section {
        private MatterCavern[] cells = new MatterCavern[2];
        private long[][] blocks = new long[2][];
        private int count;

        private void set(int position, MatterCavern cell) {
            int word = position / Long.SIZE;
            long bit = 1L << position;
            boolean known = false;
            for (int index = 0; index < count; index++) {
                if (cells[index] == cell) {
                    blocks[index][word] |= bit;
                    known = true;
                } else {
                    blocks[index][word] &= ~bit;
                }
            }
            if (!known) {
                add(cell)[word] = bit;
            }
        }

        private long[] add(MatterCavern cell) {
            if (count == cells.length) {
                cells = Arrays.copyOf(cells, count * 2);
                blocks = Arrays.copyOf(blocks, count * 2);
            }
            cells[count] = cell;
            blocks[count] = new long[SECTION_WORDS];
            return blocks[count++];
        }

        private MatterCavern cell(int position) {
            for (int index = 0; index < count; index++) {
                if ((blocks[index][position / Long.SIZE] >>> position & 1L) != 0L) {
                    return cells[index];
                }
            }
            return null;
        }

        private void clear(int position) {
            for (int index = 0; index < count; index++) {
                blocks[index][position / Long.SIZE] &= ~(1L << position);
            }
        }

        private void writeInto(DataContainer<MatterCavern> palette) {
            for (int index = 0; index < count; index++) {
                palette.setMarked(blocks[index], cells[index]);
            }
        }
    }
}
