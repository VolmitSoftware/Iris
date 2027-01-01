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

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Finds out why an assembly could never be placed, whatever the land and the seed. */
public final class AssemblyCheck {
    private final IrisAssemblyLayout layout;
    private final PieceCatalog catalog;
    private final int radius;
    private final int least;
    private final int most;
    private final List<String> problems = new ArrayList<>();

    private AssemblyCheck(IrisAssemblyLayout layout, PieceCatalog catalog, int radius) {
        this.layout = layout;
        this.catalog = catalog;
        this.radius = radius;
        this.least = (int) Math.round(layout.getCount().lowest());
        this.most = (int) Math.round(layout.getCount().highest());
    }

    /**
     * @param catalog the sizes and doors of the pack's saved objects; objects without a size are left out
     * @param radius  how far from its middle a site may reach, in blocks
     * @return one sentence each, starting with the setting it is about
     */
    public static List<String> problems(IrisAssemblyLayout layout, PieceCatalog catalog, int radius) {
        AssemblyCheck check = new AssemblyCheck(layout, catalog, radius);
        check.followers();
        check.corners();
        if (haveDoors("start", layout.getStart(), layout.getPieces().isEmpty() ? 0 : 1, catalog, check.problems) & haveDoors("pieces", layout.getPieces(), 1, catalog, check.problems)
                & haveDoors("caps", layout.getCaps(), 1, catalog, check.problems)) {
            check.sizes();
            check.numbers();
            check.ways();
            check.deadEnds();
        }
        return check.problems;
    }

    /** The same for the hand-built pieces between the rooms of a dungeon. */
    public static List<String> problems(IrisDungeonLayout layout, PieceCatalog catalog) {
        List<String> problems = new ArrayList<>();
        PieceCatalog walls = new WallDoors(catalog);
        haveDoors("passages", layout.getPassages(), 2, walls, problems);
        haveDoors("caps", layout.getCaps(), 1, walls, problems);
        return problems;
    }

    /** Whether every object is known and has doors enough. */
    private static boolean haveDoors(String list, List<IrisLayoutPiece> pieces, int least, PieceCatalog catalog, List<String> problems) {
        boolean all = true;
        for (int index = 0; index < pieces.size(); index++) {
            List<String> place = pieces.get(index).getPlace();
            for (int object = 0; object < place.size(); object++) {
                String key = place.get(object);
                String path = list + "[" + index + "].place[" + object + "] '" + key;
                if (ProceduralObjectCatalog.isProceduralKey(key)) {
                    problems.add(path + "' is a procedural object. Only saved objects can stand here.");
                    all = false;
                    continue;
                }
                boolean isKnown = catalog.size(key) != null;
                int doors = isKnown ? catalog.doors(key).size() : 0;
                if (isKnown && doors < least) {
                    problems.add(path + (doors > 0 ? "' has one door, and a way through it takes two. "
                            : catalog instanceof WallDoors walls && !walls.all().doors(key).isEmpty() ? "' has no doors in its walls. " : "' has no doors. ")
                            + "List them in " + IrisObjectDoors.FOLDER + "/" + key + ".json.");
                }
                all &= isKnown && doors >= least;
            }
        }
        return all;
    }

    /** Pieces that go up and down with the ground have to reach it, and cannot bend what stands on them or hangs under them. */
    private void followers() {
        Map<String, List<IrisLayoutPiece>> lists = Map.of("start", layout.getStart(), "pieces", layout.getPieces(), "caps", layout.getCaps());
        for (String list : List.of("start", "pieces", "caps")) {
            for (int index = 0; index < lists.get(list).size(); index++) {
                IrisLayoutPiece piece = lists.get(list).get(index);
                if (!piece.isFollowGround()) {
                    continue;
                }
                String path = list + "[" + index + "]";
                if (!isOnSurface(piece)) {
                    problems.add(path + ".followGround takes a sink of at least 1 in a buried assembly, because the piece lies under the ground without one.");
                }
                for (int object = 0; object < piece.getPlace().size(); object++) {
                    if (catalog.doors(piece.getPlace().get(object)).stream().anyMatch(PieceDoor::isFlat)) {
                        problems.add(path + ".place[" + object + "] '" + piece.getPlace().get(object)
                                + "' has a door in its top or bottom, so its columns cannot follow the ground. Turn followGround off or take the door out.");
                    }
                }
            }
        }
    }

    private void corners() {
        if (layout.meetsCaves() && layout.getStart().stream().allMatch(this::isOnSurface)) {
            problems.add("openCorners asks for corners in a cave, but no start lies under the ground. Turn buried on and leave the sink of a start at 0.");
        }
    }

    /** Doors that name what they lead to, where nothing of the kind and size can go on. */
    private void deadEnds() {
        if (layout.getPieces().isEmpty()) {
            return;
        }
        List<PieceDoor> offered = Stream.concat(layout.getPieces().stream(), layout.getCaps().stream()).flatMap(piece -> piece.getPlace().stream())
                .distinct().flatMap(key -> catalog.doors(key).stream()).toList();
        deadEnds("start", layout.getStart(), offered);
        deadEnds("pieces", layout.getPieces(), offered);
    }

    private void deadEnds(String list, List<IrisLayoutPiece> pieces, List<PieceDoor> offered) {
        for (int index = 0; index < pieces.size(); index++) {
            List<String> place = pieces.get(index).getPlace();
            for (int object = 0; object < place.size(); object++) {
                List<PieceDoor> doors = catalog.doors(place.get(object));
                for (int door = 0; door < doors.size(); door++) {
                    PieceDoor exit = doors.get(door);
                    if (exit.leadsOn() && !exit.leadsTo().equals(List.of(exit.kind())) && offered.stream().noneMatch(other -> other.matches(exit))) {
                        problems.add(list + "[" + index + "].place[" + object + "] '" + place.get(object) + "' leads to " + String.join(" or ", exit.leadsTo())
                                + " by doors[" + door + "], but no piece or cap has a door of that kind and size to go on by.");
                    }
                }
            }
        }
    }

    private void sizes() {
        for (int index = 0; index < layout.getStart().size(); index++) {
            IrisLayoutPiece start = layout.getStart().get(index);
            for (int object = 0; object < start.getPlace().size(); object++) {
                PieceSize size = catalog.size(start.getPlace().get(object));
                if (Math.max(size.width(), size.depth()) / 2 > room(start)) {
                    problems.add("start[" + index + "].place[" + object + "] '" + start.getPlace().get(object) + "' is too wide for maxSizeChunks.");
                }
            }
        }
        for (int index = 0; index < layout.getPieces().size(); index++) {
            IrisLayoutPiece piece = layout.getPieces().get(index);
            int side = 2 * room(piece) + 1;
            if (piece.getMin() > 0 && piece.getPlace().stream().map(catalog::size).allMatch(size -> Math.max(size.width(), size.depth()) > side)) {
                problems.add("pieces[" + index + "] is too wide for maxSizeChunks.");
            }
        }
    }

    /** How far from the middle of the site the piece may reach. */
    private int room(IrisLayoutPiece piece) {
        return radius - AssemblyLand.margin(!isOnSurface(piece));
    }

    private boolean isOnSurface(IrisLayoutPiece piece) {
        return AssemblySetting.isOnSurface(layout, piece);
    }

    private void numbers() {
        int required = 1 + layout.getPieces().stream().mapToInt(IrisLayoutPiece::getMin).sum();
        if (required > most) {
            problems.add("count allows at most " + most + " pieces, but the start and every min make " + required + ".");
            return;
        }
        int allowed = 1 + layout.getPieces().stream().mapToInt(IrisLayoutPiece::getMax).sum();
        if (allowed < least && layout.getPieces().stream().allMatch(piece -> piece.getMax() > 0)) {
            problems.add("count asks for at least " + least + " pieces, but the start and every max make " + allowed + ".");
        }
        for (int index = 0; index < layout.getPieces().size(); index++) {
            IrisLayoutPiece piece = layout.getPieces().get(index);
            if (piece.getMin() > 0 && !hasPlace(piece)) {
                problems.add("pieces[" + index + "] has a min, but no piece lies in its zone.");
            }
        }
    }

    private boolean hasPlace(IrisLayoutPiece piece) {
        for (int count = Math.max(2, least); count <= most; count++) {
            for (int place = 1; place < count; place++) {
                if (piece.mayStand(place / (count - 1D))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Follows the doors from the start on, as if there were always room. */
    private void ways() {
        List<PieceDoor> reached = new ArrayList<>();
        int exits = 0;
        for (IrisLayoutPiece start : layout.getStart()) {
            for (String key : start.getPlace()) {
                List<PieceDoor> doors = leadingOn(start, key);
                reached.addAll(doors);
                exits = Math.max(exits, doors.size());
            }
        }
        List<IrisLayoutPiece> next = new ArrayList<>(layout.getPieces());
        boolean goesOn = false;
        while (next.removeIf(piece -> reach(piece, reached))) {
            goesOn = true;
        }
        for (IrisLayoutPiece piece : next) {
            if (piece.getMin() > 0) {
                problems.add("pieces[" + layout.getPieces().indexOf(piece) + "] has a min, but none of its doors fits one that leads there.");
            }
        }
        if (least < 2) {
            return;
        }
        boolean ends = layout.getPieces().stream().allMatch(piece -> next.contains(piece) || piece.getPlace().stream().noneMatch(this::leadsThrough));
        if (!goesOn) {
            problems.add("count asks for at least " + least + " pieces, but nothing goes on from the doors of the start.");
        } else if (ends && 1 + exits < least) {
            problems.add("count asks for at least " + least + " pieces, but every way ends after " + (1 + exits) + ".");
        } else if (!hasCover(next)) {
            problems.add("cover is more than the sink of the start leaves over the pieces that go on from it.");
        }
    }

    /** Whether one can come in by a door of the object and go on by another. */
    private boolean leadsThrough(String key) {
        return catalog.doors(key).size() > 1 && catalog.doors(key).stream().anyMatch(PieceDoor::leadsOn);
    }

    /** The doors of a start others go on from: all but its way in and those that lead nowhere. */
    private List<PieceDoor> leadingOn(IrisLayoutPiece start, String key) {
        List<PieceDoor> doors = new ArrayList<>(catalog.doors(key));
        if (isOnSurface(start) && !start.isFollowGround()) {
            doors.remove(FittedPiece.wayIn(doors, start.getSink()));
        }
        doors.removeIf(door -> !door.leadsOn());
        return doors;
    }

    /** Whether some object of the entry goes on from the doors reached so far; its own then count too. */
    private boolean reach(IrisLayoutPiece piece, List<PieceDoor> reached) {
        List<PieceDoor> further = new ArrayList<>();
        for (String key : piece.getPlace()) {
            List<PieceDoor> doors = catalog.doors(key);
            if (doors.stream().anyMatch(door -> reached.stream().anyMatch(door::matches))) {
                further.addAll(doors);
            }
        }
        reached.addAll(further);
        return !further.isEmpty();
    }

    /** Whether some piece fits under the ground right behind some start. */
    private boolean hasCover(List<IrisLayoutPiece> unreached) {
        for (IrisLayoutPiece start : layout.getStart()) {
            for (String key : start.getPlace()) {
                for (PieceDoor out : leadingOn(start, key)) {
                    for (IrisLayoutPiece piece : layout.getPieces()) {
                        if (!unreached.contains(piece) && hasCover(start, out, piece)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean hasCover(IrisLayoutPiece start, PieceDoor out, IrisLayoutPiece piece) {
        boolean between = isOnSurface(start) && !isOnSurface(piece);
        for (String key : piece.getPlace()) {
            for (PieceDoor in : catalog.doors(key)) {
                int highest = out.y() - in.y() + catalog.size(key).height() - 1;
                if (in.matches(out) && (!between || out.isFlat() || start.getSink() - 1 - highest >= layout.getCover())) {
                    return true;
                }
            }
        }
        return false;
    }
}
