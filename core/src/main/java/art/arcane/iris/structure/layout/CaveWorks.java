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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.List;

/** What a site does where caves meet it, which only shows once the terrain exists: it closes its walls against them, and may open a way out into one. */
public final class CaveWorks {
    public static final CaveWorks NONE = new CaveWorks(List.of(), List.of(), List.of(), null);
    private static final int WAY_HEIGHT = 3;
    /** A way out climbs or falls one block in this many. */
    private static final int WAY_SLOPE = 2;
    private static final int MAX_CLIMB = 4;
    /** Boards go over all of a floor once caves took one block of it in this many. */
    private static final int BOARDED = 8;

    private final List<Seal> seals;
    private final List<List<Seal>> floors;
    private final List<Mouth> mouths;
    private final NativeBlockState floor;

    /**
     * @param floors the floors of rooms in bare rock, each boarded over as a whole where a cave took much of it
     * @param mouths where a way out may start; the one with the nearest cave is dug
     * @param floor  what the way out is floored with where it crosses a gap
     */
    CaveWorks(List<Seal> seals, List<List<Seal>> floors, List<Mouth> mouths, NativeBlockState floor) {
        this.seals = List.copyOf(seals);
        this.floors = floors.stream().map(List::copyOf).toList();
        this.mouths = List.copyOf(mouths);
        this.floor = floor;
    }

    /** Call it after the site's objects are written. */
    public void apply(GroundSpace space) {
        close(space, seals, false);
        for (List<Seal> boards : floors) {
            long gone = boards.stream().filter(board -> space.isOpen(board.x, board.y, board.z)).count();
            close(space, boards, gone * BOARDED >= boards.size());
        }
        Way nearest = null;
        for (Mouth mouth : mouths) {
            Way way = way(space, mouth, nearest == null ? mouth.reach : nearest.length - 1);
            nearest = way == null ? nearest : way;
        }
        if (nearest != null) {
            dig(space, nearest);
        }
    }

    private static void close(GroundSpace space, List<Seal> seals, boolean all) {
        for (Seal seal : seals) {
            if (all || space.isOpen(seal.x, seal.y, seal.z)) {
                space.put(seal.x, seal.y, seal.z, seal.block);
            }
        }
    }

    /** The shortest way to a dry cave one can stand in, going straight out. */
    private static Way way(GroundSpace space, Mouth mouth, int longest) {
        for (int length = 1; length <= longest; length++) {
            int x = mouth.x + mouth.ahead.stepX() * length;
            int z = mouth.z + mouth.ahead.stepZ() * length;
            for (int climb = 0; climb <= Math.min(MAX_CLIMB, length / WAY_SLOPE); climb++) {
                if (isStandable(space, x, mouth.floor + climb, z)) {
                    return new Way(mouth, length, climb);
                }
                if (climb > 0 && mouth.floor - climb >= mouth.lowest && isStandable(space, x, mouth.floor - climb, z)) {
                    return new Way(mouth, length, -climb);
                }
            }
        }
        return null;
    }

    private static boolean isStandable(GroundSpace space, int x, int floor, int z) {
        return !space.isOpen(x, floor, z) && isDry(space, x, floor + 1, z) && isDry(space, x, floor + 2, z);
    }

    private static boolean isDry(GroundSpace space, int x, int y, int z) {
        return space.isOpen(x, y, z) && !space.isFlooded(x, y, z);
    }

    private void dig(GroundSpace space, Way way) {
        Mouth mouth = way.mouth;
        BlockFace right = mouth.ahead.turned(1);
        for (int step = -mouth.wall; step < way.length; step++) {
            int level = mouth.floor + (step <= 0 ? 0 : Math.round((float) way.climb * step / way.length));
            for (int sideways = -((mouth.width - 1) / 2); sideways <= mouth.width / 2; sideways++) {
                int x = mouth.x + mouth.ahead.stepX() * step + right.stepX() * sideways;
                int z = mouth.z + mouth.ahead.stepZ() * step + right.stepZ() * sideways;
                for (int y = level + 1; y <= level + WAY_HEIGHT; y++) {
                    if (!space.isFlooded(x, y, z)) {
                        space.dig(x, y, z);
                    }
                }
                if (space.isOpen(x, level, z)) {
                    space.put(x, level, z, floor);
                }
            }
        }
    }

    /** A block of the site's hull that is only needed where a cave took the rock. */
    record Seal(int x, int y, int z, NativeBlockState block) {
    }

    /**
     * @param x      the first column outside the wall
     * @param floor  the world height of the floor it leads out from
     * @param wall   how many blocks of wall there are to break through
     * @param reach  how far out it may go
     * @param lowest the lowest floor it may lead to
     */
    record Mouth(int x, int z, int floor, BlockFace ahead, int wall, int width, int reach, int lowest) {
    }

    private record Way(Mouth mouth, int length, int climb) {
    }
}
