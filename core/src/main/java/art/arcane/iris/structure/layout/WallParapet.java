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

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/** The battlements of a wall column by column, counted along every straight face from one corner to the next. */
final class WallParapet {
    private final Long2ObjectOpenHashMap<Place> places = new Long2ObjectOpenHashMap<>();

    /**
     * One column of it.
     *
     * @param walk   the height of the walk it guards, the lower one where two sides of the wall meet
     * @param top    the height it rises from, the higher one there
     * @param merlon whether it is one of the raised pieces
     * @param braced whether a corbel holds it where it stands out over the wall
     */
    record Place(int walk, int top, boolean merlon, boolean braced) {
        private Place joined(Place other) {
            return new Place(Math.min(walk, other.walk), Math.max(top, other.top), merlon || other.merlon, braced || other.braced);
        }
    }

    /** @param out how many blocks in front of the middle of the wall it stands */
    WallParapet(WallTrace trace, WallLevels levels, int out) {
        WallLine line = trace.line();
        int sides = line.corners().size();
        for (int side = 0; side < sides; side++) {
            WallCorner corner = line.corners().get(side);
            WallCorner next = line.corners().get((side + 1) % sides);
            int alongX = Integer.signum(next.x() - corner.x());
            int alongZ = Integer.signum(next.z() - corner.z());
            int length = Math.max(Math.abs(next.x() - corner.x()), Math.abs(next.z() - corner.z()));
            int from = -out * bend(line, Math.floorMod(side - 1, sides), side);
            int to = length + out * bend(line, side, (side + 1) % sides);
            int start = from;
            for (int at = from; at <= to; at++) {
                int step = line.firstStep(side) + Math.clamp(at, 0, length);
                int further = line.firstStep(side) + Math.clamp(at + 1L, 0, length);
                if (at < to && trace.span(step) == trace.span(further) && trace.isOpen(step) == trace.isOpen(further) && levels.top(step) == levels.top(further)) {
                    continue;
                }
                for (int along = start; along <= at; along++) {
                    long key = GroundWorks.key(corner.x() + alongX * along + (int) line.outX(side) * out, corner.z() + alongZ * along + (int) line.outZ(side) * out);
                    int guarded = line.firstStep(side) + Math.clamp(along, 0, length);
                    Place place = new Place(levels.walk(guarded), levels.top(guarded), isMerlon(along - start, at - start + 1), (along - start) % 2 == 0 || along == at);
                    places.merge(key, place, Place::joined);
                }
                start = at + 1;
            }
        }
    }

    /** Whether the wall turns into the site (1) or out of it (-1) from one side to the next. */
    private static int bend(WallLine line, int side, int next) {
        return line.outX(side) * line.outZ(next) - line.outZ(side) * line.outX(next) > 0 ? 1 : -1;
    }

    /** Raised pieces two blocks wide with gaps of one, so that a face starts and ends with one. */
    static boolean isMerlon(int at, int blocks) {
        if (blocks == 3 || blocks == 4) {
            return at == 0 || at == blocks - 1;
        }
        int uneven = Math.floorMod(blocks - 2, 3);
        int place = uneven == 0 ? at : uneven == 1 ? Math.max(0, at - 1) : Math.clamp(at - 1L, 0, Math.max(0, blocks - 3));
        return blocks < 3 || place % 3 < 2;
    }

    /** What stands on a column; null for one that is not part of it. */
    Place at(int x, int z) {
        return places.get(GroundWorks.key(x, z));
    }
}
