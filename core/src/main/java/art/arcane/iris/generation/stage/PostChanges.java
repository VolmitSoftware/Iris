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

package art.arcane.iris.generation.stage;

import art.arcane.iris.structure.layout.ShapedGround;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.ArrayList;
import java.util.List;

/** What the post stage changed in one chunk, in the order it did. */
public final class PostChanges {
    private final List<Change> changes = new ArrayList<>();

    void add(int x, int y, int z, NativeBlockState before, NativeBlockState after) {
        changes.add(new Change(x, y, z, before, after));
    }

    /** Puts back the columns a structure shaped, except where something else was written since. */
    void undo(ShapedGround shaped, Hunk<NativeBlockState> output) {
        for (Change change : changes.reversed()) {
            if (shaped.isShaped(change.x(), change.z()) && change.after().equals(output.get(change.x(), change.y(), change.z()))) {
                output.set(change.x(), change.y(), change.z(), change.before());
            }
        }
    }

    private record Change(int x, int y, int z, NativeBlockState before, NativeBlockState after) {
    }
}
