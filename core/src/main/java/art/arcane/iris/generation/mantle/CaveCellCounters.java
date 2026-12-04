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

import java.util.concurrent.atomic.LongAdder;

/**
 * Process-wide tallies of cell kernel decisions: cells decided solid or open from their corners, mixed cells that
 * were interpolated per column, and heights that fell back to exact sampling.
 */
public record CaveCellCounters(long solidCells, long openCells, long mixedCells, long exactRows) {
    private static final LongAdder SOLID_CELLS = new LongAdder();
    private static final LongAdder OPEN_CELLS = new LongAdder();
    private static final LongAdder MIXED_CELLS = new LongAdder();
    private static final LongAdder EXACT_ROWS = new LongAdder();

    public static CaveCellCounters snapshot() {
        return new CaveCellCounters(SOLID_CELLS.sum(), OPEN_CELLS.sum(), MIXED_CELLS.sum(), EXACT_ROWS.sum());
    }

    static void flush(CaveCarveScratch scratch) {
        scratch.solidCells = flush(SOLID_CELLS, scratch.solidCells);
        scratch.openCells = flush(OPEN_CELLS, scratch.openCells);
        scratch.mixedCells = flush(MIXED_CELLS, scratch.mixedCells);
        scratch.exactRows = flush(EXACT_ROWS, scratch.exactRows);
    }

    private static long flush(LongAdder total, long pending) {
        if (pending != 0L) {
            total.add(pending);
        }
        return 0L;
    }

    public long decided() {
        return solidCells + openCells;
    }

    public long evaluated() {
        return mixedCells;
    }

    public String machineLine() {
        return "IRIS_GENPROBE_CARVE_CELLS solid=" + solidCells + " open=" + openCells + " mixed=" + mixedCells
                + " exact_rows=" + exactRows;
    }
}
