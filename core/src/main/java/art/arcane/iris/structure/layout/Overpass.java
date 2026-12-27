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

/**
 * An object as it stands on the ground.
 *
 * @param y   the ground it stands on
 * @param top its highest layer
 */
record Overpass(PieceOutline outline, int y, int top) {
    /** Keeps the land out of the object where it passes over or under the ground. */
    void clear(LayoutDraft draft, int bottom) {
        outline.passing().forEach((column, range) -> draft.clear(GroundWorks.x(column), GroundWorks.z(column),
                range.isUnderIt() ? top : bottom, y + range.lowest(), y + range.highest()));
    }
}
