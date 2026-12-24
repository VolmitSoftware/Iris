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
 * What happens to one column before the pieces go down.
 *
 * @param y         the world height of the finished ground block
 * @param kind      how the column reaches that height
 * @param surface   what it is finished with
 * @param headroom  how many blocks above the ground are emptied of terrain, and of every tree and object that reaches in
 * @param fence     what stands on the ground here; null for nothing
 */
public record GroundColumn(int y, Kind kind, GroundSurface surface, int headroom, GroundFence fence) {
    public enum Kind {
        /** Cut down or filled up to the height. */
        GROUND,
        /** A deck of one block with whatever is below left open, for bridges. Where the ground reaches it, it is cut like GROUND. */
        DECK
    }

    public GroundColumn(int y, Kind kind, GroundSurface surface, int headroom) {
        this(y, kind, surface, headroom, null);
    }

    public GroundColumn withSurface(GroundSurface finish) {
        return new GroundColumn(y, kind, finish, headroom, fence);
    }

    public GroundColumn withFence(GroundFence standing) {
        return new GroundColumn(y, kind, surface, headroom, standing);
    }
}
