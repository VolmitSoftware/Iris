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
import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Stands objects of the pack in the rooms of a dungeon, always leaving a way from door to door. */
final class DungeonFurnisher {
    private static final int FAR_WALL_STRAY = 3;

    private final DungeonSetting set;
    private final DungeonMap map;
    private final RNG rng;

    DungeonFurnisher(DungeonSetting set, DungeonMap map, long seed) {
        this.set = set;
        this.map = map;
        this.rng = DungeonSetting.random(seed);
    }

    void furnish() {
        for (IrisDungeonContent content : set.layout.getContents()) {
            PieceDraw objects = new PieceDraw(content.getObjects(), set.context.pieces());
            if (objects.isEmpty() || content.getArea() == DungeonArea.CORRIDORS) {
                continue;
            }
            for (DungeonRoom room : map.rooms()) {
                if (room.isBuilt() && room.isEnd() == (content.getArea() == DungeonArea.END) && PieceDraw.isInZone(content.getZone(), room.zone())) {
                    for (int left = count(content, room.zone()); left > 0; left--) {
                        stand(content.getAt(), objects, room);
                    }
                }
            }
        }
    }

    /** A fraction is the chance of one more. */
    private int count(IrisDungeonContent content, double zone) {
        double count = Math.max(0, content.getCount().sample(rng, zone));
        int whole = (int) count;
        return count > whole && rng.nextDouble() < count - whole ? whole + 1 : whole;
    }

    private void stand(FurnitureSpot spot, PieceDraw objects, DungeonRoom room) {
        DungeonFloor floor = room.plan(set);
        PieceDraw.Option object = objects.draw(rng, room.zone());
        if (object == null) {
            return;
        }
        for (int gap = 1; gap >= 0; gap--) {
            for (Place place : places(spot, room, floor)) {
                if (stand(object, room, floor, place, gap)) {
                    objects.place(object);
                    return;
                }
            }
        }
    }

    /** Where something could stand, the best place first. */
    private List<Place> places(FurnitureSpot spot, DungeonRoom room, DungeonFloor floor) {
        return switch (spot) {
            case WALL, HIGH_ON_WALL -> cells(floor, (x, z) -> floor.walls(x, z) == 1 && !floor.isWay(x, z) && !floor.isRaised(x, z));
            case CORNER -> cells(floor, (x, z) -> floor.walls(x, z) >= 2 && !floor.isWay(x, z) && !floor.isRaised(x, z));
            case FAR_WALL -> farWall(room, floor);
            case MIDDLE, ROWS, CEILING, FLOOR -> middle(room, floor);
        };
    }

    private List<Place> middle(DungeonRoom room, DungeonFloor floor) {
        LayoutBounds inside = floor.inside();
        List<Place> places = new ArrayList<>();
        for (Place cell : cells(floor, (x, z) -> floor.walls(x, z) == 0 && !floor.isRaised(x, z))) {
            places.add(new Place(cell.x, cell.z, room.ahead().opposite(), false));
        }
        places.sort(Comparator.comparingInt(place -> Math.abs(2 * place.x - inside.minX() - inside.maxX()) + Math.abs(2 * place.z - inside.minZ() - inside.maxZ())));
        return places;
    }

    /** The middle of the far wall first, then further to its sides. On a platform there is room to walk behind it. */
    private static List<Place> farWall(DungeonRoom room, DungeonFloor floor) {
        LayoutBounds inside = floor.inside();
        BlockFace ahead = room.ahead();
        BlockFace right = ahead.turned(1);
        int x = ahead.stepX() == 0 ? (inside.minX() + inside.maxX()) / 2 : ahead.stepX() > 0 ? inside.maxX() : inside.minX();
        int z = ahead.stepZ() == 0 ? (inside.minZ() + inside.maxZ()) / 2 : ahead.stepZ() > 0 ? inside.maxZ() : inside.minZ();
        List<Place> places = new ArrayList<>();
        for (int stray = 0; stray <= FAR_WALL_STRAY; stray++) {
            for (int back = floor.dais() > 0 ? 1 : 0; back >= 0; back--) {
                for (int side = -1; side <= (stray == 0 ? -1 : 1); side += 2) {
                    places.add(new Place(x - ahead.stepX() * back + right.stepX() * stray * side, z - ahead.stepZ() * back + right.stepZ() * stray * side,
                            ahead.opposite(), true));
                }
            }
        }
        return places;
    }

    /** The free columns that are wanted, in a random order. */
    private List<Place> cells(DungeonFloor floor, Cells wanted) {
        LayoutBounds inside = floor.inside();
        List<Place> places = new ArrayList<>();
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                if (floor.isFree(x, z) && wanted.has(x, z)) {
                    BlockFace wall = floor.wall(x, z);
                    places.add(rng.nextInt(places.size() + 1), new Place(x, z, wall == null ? null : wall.opposite(), true));
                }
            }
        }
        return places;
    }

    private boolean stand(PieceDraw.Option object, DungeonRoom room, DungeonFloor floor, Place place, int gap) {
        LayoutBounds columns = place.footprint(object.size());
        boolean raised = floor.isRaised(place.x, place.z);
        int rise = floor.level(place.x, place.z);
        if (!isFree(floor, columns, rise, gap) || object.size().height() - object.entry().getSink() > headroom(floor, columns) - rise) {
            return false;
        }
        if (!raised && !floor.staysPassable(room, columns)) {
            return false;
        }
        floor.take(columns);
        LayoutBounds around = object.size().footprint(0, 0, place.front);
        map.stand(new DungeonMap.Standing(object, columns.minX() - around.minX(), room.floor() + rise + 1 - object.entry().getSink(),
                columns.minZ() - around.minZ(), place.front));
        return true;
    }

    private static boolean isFree(DungeonFloor floor, LayoutBounds columns, int level, int gap) {
        LayoutBounds around = columns.grown(gap);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                boolean covered = columns.contains(x, z);
                if (covered && (!floor.isFree(x, z) || floor.level(x, z) != level) || !covered && floor.isTaken(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int headroom(DungeonFloor floor, LayoutBounds columns) {
        int headroom = Integer.MAX_VALUE;
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                headroom = Math.min(headroom, floor.headroom(x, z));
            }
        }
        return headroom;
    }

    private interface Cells {
        boolean has(int x, int z);
    }

    /**
     * @param front  the side it faces
     * @param backed whether its back goes against the wall behind the position, instead of its middle onto the position
     */
    private record Place(int x, int z, BlockFace front, boolean backed) {
        private LayoutBounds footprint(PieceSize size) {
            LayoutBounds around = size.footprint(0, 0, front);
            int back = !backed ? 0 : switch (front) {
                case EAST -> around.minX();
                case WEST -> around.maxX();
                case SOUTH -> around.minZ();
                default -> around.maxZ();
            };
            return size.footprint(x - (front.stepX() == 0 ? 0 : back), z - (front.stepZ() == 0 ? 0 : back), front);
        }
    }
}
