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

package art.arcane.iris.probe.browser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What was found while a file was read, together with the snippets and expressions in it. */
final class Reading {
    final Set<String> files = new HashSet<>();
    /** Every value that was read. Two readings with the same content have the same result. */
    final StringBuilder content = new StringBuilder();
    final List<Part> parts = new ArrayList<>();

    <T> T add(T value) {
        String text = String.valueOf(value);
        content.append(text.length()).append(':').append(text);
        return value;
    }

    /** An object of the result and where it is written. */
    record Part(Object value, PackProblem.Place place) {
    }
}
