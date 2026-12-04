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

package art.arcane.iris.structure.placement;

/** A structure start and its squared block distance from the locate origin. */
record LocatedStart(StructureStart start, long distanceSquared) {

    /** The closer of the two; the incumbent wins ties and a missing candidate never replaces it. */
    static LocatedStart nearer(LocatedStart incumbent, LocatedStart candidate) {
        if (candidate == null) {
            return incumbent;
        }
        if (incumbent == null || candidate.distanceSquared() < incumbent.distanceSquared()) {
            return candidate;
        }
        return incumbent;
    }
}
