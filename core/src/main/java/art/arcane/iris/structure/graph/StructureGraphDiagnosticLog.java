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

package art.arcane.iris.structure.graph;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The diagnostics of one graph compilation in the order they were found, each reported once per key. */
final class StructureGraphDiagnosticLog {
    private final List<StructureGraphDiagnostic> diagnostics = new ArrayList<>();
    private final Set<String> reportedKeys = new HashSet<>();

    void add(StructureGraphDiagnostic.Code code, String message, String deduplicationKey) {
        if (reportedKeys.add(code.name() + ":" + deduplicationKey)) {
            diagnostics.add(new StructureGraphDiagnostic(code, message));
        }
    }

    List<StructureGraphDiagnostic> diagnostics() {
        return diagnostics;
    }
}
