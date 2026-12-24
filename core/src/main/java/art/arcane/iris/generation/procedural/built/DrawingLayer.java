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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

import java.util.List;

@Description("One layer of a drawing, or several alike on top of each other. A layer without rows leaves its height as it is.")
public final class DrawingLayer {
    @FreeText
    @Description("The layer seen from above: the first row is the back, the last the front, the south. Each character is one block, from left to right. A space changes nothing there.")
    @ArrayType(type = String.class)
    private List<String> rows = List.of();

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_DRAWING_SIZE)
    @Description("Blocks up the rows repeat for.")
    private int height = 1;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_DRAWING_SIZE)
    @Description("Empty columns left of the rows, so they need not be written as spaces.")
    private int right = 0;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_DRAWING_SIZE)
    @Description("Empty rows behind the first one, so they need not be written.")
    private int out = 0;

    List<String> rows() {
        return rows == null ? List.of() : rows.stream().map(row -> row == null ? "" : row).toList();
    }

    int height() {
        return height;
    }

    int right() {
        return right;
    }

    int out() {
        return out;
    }

    /** Columns from the left border of the drawing to the end of the longest row. */
    int width() {
        return right + rows().stream().mapToInt(String::length).max().orElse(0);
    }

    /** Rows from the back border of the drawing to the last row. */
    int depth() {
        return out + rows().size();
    }
}
