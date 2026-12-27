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

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** What a site does where caves meet it, which only shows once the terrain exists: it closes its walls against them, and may open a way out into one. */
public final class CaveWorks {
    /** How far out of the site a way into a cave can lead, in blocks. */
    public static final int WAY_REACH = PackLimits.MAX_DUNGEON_CAVE_REACH + 1;
    /** How far apart the caves can be, in blocks, that decide together what is done: all the ways out of a dungeon's first room. */
    public static final int REACH = PackLimits.MAX_DUNGEON_ROOM_SIZE + 2 * WAY_REACH;
    public static final CaveWorks NONE = new CaveWorks(List.of(), List.of(), List.of(), null);
    private static final int WAY_HEIGHT = 3;
    /** A way out climbs or falls one block in this many. */
    private static final int WAY_SLOPE = 2;
    private static final int MAX_CLIMB = 4;
    /** Boards go over all of a floor once caves took one block of it in this many. */
    private static final int BOARDED = 8;
    private static final long SEAL_BYTES = HeapBytes.object(3L * Integer.BYTES + HeapBytes.REFERENCE);
    private static final LayoutBounds EVERYWHERE = new LayoutBounds(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);

    private final List<Seal> seals;
    private final List<Floor> floors;
    private final List<Mouth> mouths;
    private final NativeBlockState floor;

    /**
     * @param floors the floors of rooms in bare rock, each boarded over as a whole where a cave took much of it
     * @param mouths where a way out may start; the one with the nearest cave is dug
     * @param floor  what the way out is floored with where it crosses a gap
     */
    CaveWorks(List<Seal> seals, List<List<Seal>> floors, List<Mouth> mouths, NativeBlockState floor) {
        this.seals = List.copyOf(seals);
        this.floors = floors.stream().filter(boards -> !boards.isEmpty()).map(Floor::of).toList();
        this.mouths = List.copyOf(mouths);
        this.floor = floor;
    }

    /** Call it after the site's objects are written. */
    public void apply(GroundSpace space) {
        apply(space, new Meeting(this), space, EVERYWHERE);
    }

    /**
     * Works on the columns inside the bounds, after the site's objects are written there.
     *
     * @param meeting the same for all parts of a site
     * @param caves   the caves of the whole site, as they are before anything of it is written
     */
    public void apply(GroundSpace space, Meeting meeting, CaveSpace caves, LayoutBounds part) {
        close(space, seals, part, false);
        for (int index = 0; index < floors.size(); index++) {
            if (floors.get(index).columns.intersects(part, 0)) {
                close(space, floors.get(index).boards, part, meeting.isBoarded(index, caves));
            }
        }
        if (mouths.stream().anyMatch(mouth -> mouth.columns().intersects(part, 0))) {
            meeting.way(caves).ifPresent(way -> dig(space, way, part));
        }
    }

    /** About how much memory the works take. */
    public long heapBytes() {
        long blocks = seals.size();
        for (Floor boards : floors) {
            blocks += boards.boards.size();
        }
        return blocks * (HeapBytes.REFERENCE + SEAL_BYTES);
    }

    private static void close(GroundSpace space, List<Seal> seals, LayoutBounds part, boolean all) {
        for (Seal seal : seals) {
            if (part.contains(seal.x, seal.z) && (all || space.isOpen(seal.x, seal.y, seal.z))) {
                space.put(seal.x, seal.y, seal.z, seal.block);
            }
        }
    }

    private Way nearestWay(CaveSpace caves) {
        Way nearest = null;
        for (Mouth mouth : mouths) {
            Way way = way(caves, mouth, nearest == null ? mouth.reach : nearest.length - 1);
            nearest = way == null ? nearest : way;
        }
        return nearest;
    }

    /** The shortest way to a dry cave one can stand in, going straight out. */
    private static Way way(CaveSpace space, Mouth mouth, int longest) {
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

    private static boolean isStandable(CaveSpace space, int x, int floor, int z) {
        return !space.isOpen(x, floor, z) && isDry(space, x, floor + 1, z) && isDry(space, x, floor + 2, z);
    }

    private static boolean isDry(CaveSpace space, int x, int y, int z) {
        return space.isOpen(x, y, z) && !space.isFlooded(x, y, z);
    }

    private void dig(GroundSpace space, Way way, LayoutBounds part) {
        Mouth mouth = way.mouth;
        BlockFace right = mouth.ahead.turned(1);
        for (int step = -mouth.wall; step < way.length; step++) {
            int level = mouth.floor + (step <= 0 ? 0 : Math.round((float) way.climb * step / way.length));
            for (int sideways = -((mouth.width - 1) / 2); sideways <= mouth.width / 2; sideways++) {
                int x = mouth.x + mouth.ahead.stepX() * step + right.stepX() * sideways;
                int z = mouth.z + mouth.ahead.stepZ() * step + right.stepZ() * sideways;
                if (!part.contains(x, z)) {
                    continue;
                }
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
        /** All that a way from here may take. */
        LayoutBounds columns() {
            BlockFace right = ahead.turned(1);
            LayoutBounds near = side(right, -((width - 1) / 2));
            return near.union(side(right, width / 2));
        }

        private LayoutBounds side(BlockFace right, int sideways) {
            int startX = x + right.stepX() * sideways;
            int startZ = z + right.stepZ() * sideways;
            LayoutBounds inside = new LayoutBounds(startX - ahead.stepX() * wall, startZ - ahead.stepZ() * wall, startX - ahead.stepX() * wall, startZ - ahead.stepZ() * wall);
            return inside.union(new LayoutBounds(startX + ahead.stepX() * reach, startZ + ahead.stepZ() * reach, startX + ahead.stepX() * reach, startZ + ahead.stepZ() * reach));
        }
    }

    private record Floor(List<Seal> boards, LayoutBounds columns) {
        private static Floor of(List<Seal> boards) {
            return new Floor(List.copyOf(boards), boards.stream().map(board -> new LayoutBounds(board.x, board.z, board.x, board.z)).reduce(LayoutBounds::union).orElseThrow());
        }
    }

    private record Way(Mouth mouth, int length, int climb) {
    }

    /** What the caves decide for a whole site, found out by the first part that needs it. The answer is the same whoever finds it. */
    public static final class Meeting {
        private final CaveWorks works;
        private final AtomicReferenceArray<Boolean> boarded;
        private volatile Optional<Way> way;

        public Meeting(CaveWorks works) {
            this.works = works;
            this.boarded = new AtomicReferenceArray<>(works.floors.size());
        }

        private boolean isBoarded(int index, CaveSpace caves) {
            Boolean known = boarded.get(index);
            if (known == null) {
                List<Seal> boards = works.floors.get(index).boards;
                long gone = boards.stream().filter(board -> caves.isOpen(board.x, board.y, board.z)).count();
                known = gone * BOARDED >= boards.size();
                boarded.set(index, known);
            }
            return known;
        }

        private Optional<Way> way(CaveSpace caves) {
            Optional<Way> known = way;
            if (known == null) {
                known = Optional.ofNullable(works.nearestWay(caves));
                way = known;
            }
            return known;
        }
    }
}
