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

package art.arcane.iris.pack;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;

import java.lang.reflect.Field;

/** Holds the numbers of a pack to the limits their settings name. */
final class NumberLimits {
    private NumberLimits() {
    }

    /** What is wrong with the numbers from {@code lowest} to {@code highest} in the field, such as {@code must be between 1 and 64}; null for nothing. */
    static String problem(Field field, double lowest, double highest) {
        MinNumber min = field.getAnnotation(MinNumber.class);
        MaxNumber max = field.getAnnotation(MaxNumber.class);
        // Written so that NaN lies outside too.
        if ((min == null || lowest >= min.value()) && (max == null || highest <= max.value())) {
            return null;
        }
        return max == null ? "must be at least " + number(min.value())
                : min == null ? "must be at most " + number(max.value())
                : "must be between " + number(min.value()) + " and " + number(max.value());
    }

    private static String number(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }
}
