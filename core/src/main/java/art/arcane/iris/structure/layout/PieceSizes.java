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

package art.arcane.iris.structure.layout;

import java.util.List;

/** A catalog that bakes no object for its outline. A plan made with it stands wherever the full one does, but its ground is not the final one. */
public record PieceSizes(PieceCatalog all) implements PieceCatalog {
    @Override
    public PieceSize size(String key) {
        return all.size(key);
    }

    @Override
    public ParamRange param(String key, String name) {
        return all.param(key, name);
    }

    @Override
    public List<PieceDoor> doors(String key) {
        return all.doors(key);
    }

    @Override
    public boolean knowsOutlines() {
        return false;
    }
}
