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

package art.arcane.iris.structure.authoring;

import java.io.IOException;

/** A pinned read-set file changed while a transaction was being prepared. */
final class StructureReadSetChangedException extends IOException {
    private final StructureWriteResult.Conflict conflict;

    StructureReadSetChangedException(StructureWriteResult.Conflict conflict) {
        super("Structure transaction read set changed at " + conflict.relativePath()
                + ": " + conflict.detail());
        this.conflict = conflict;
    }

    StructureWriteResult.Conflict conflict() {
        return conflict;
    }
}
