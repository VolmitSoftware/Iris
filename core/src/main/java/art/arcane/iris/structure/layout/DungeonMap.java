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
import java.util.ArrayList;
import java.util.List;

/** The rooms and corridors dug so far, and the rock that is taken. */
final class DungeonMap {
    private final LayoutBounds reach;
    private final List<DungeonRoom> rooms = new ArrayList<>();
    private final List<DungeonLink> links = new ArrayList<>();
    private final List<Taken> taken = new ArrayList<>();
    private final List<Standing> standing = new ArrayList<>();
    private final List<FittedPiece> caps = new ArrayList<>();

    DungeonMap(LayoutBounds reach) {
        this.reach = reach;
    }

    /** Whether the space is in reach and nothing but {@code except} comes closer than {@code gap} blocks to it, in any direction. */
    boolean isFree(LayoutBox box, int gap, DungeonRoom except) {
        return isFree(box, gap, except, except);
    }

    boolean isFree(LayoutBox box, int gap, DungeonRoom except, DungeonRoom other) {
        if (!reach.contains(box.columns())) {
            return false;
        }
        for (Taken space : taken) {
            boolean counts = space.room == null || space.room != except && space.room != other;
            if (counts && space.box.intersects(box, gap)) {
                return false;
            }
        }
        return true;
    }

    /** Whether nothing but one space on the map comes closer than a block. */
    boolean isFreeBeside(LayoutBox box, LayoutBox except) {
        return reach.contains(box.columns()) && taken.stream().allMatch(space -> space.box.equals(except) || !space.box.intersects(box, 1));
    }

    LayoutBounds reach() {
        return reach;
    }

    /** How many spaces are taken. More are added at the end, none ever goes away. */
    int spaces() {
        return taken.size();
    }

    LayoutBox space(int index) {
        return taken.get(index).box;
    }

    void add(DungeonRoom room) {
        rooms.add(room);
        taken.add(new Taken(room.box(), room));
    }

    /** Adds a corridor and opens the walls it meets. */
    void add(DungeonLink link, RoomDoor fromDoor, RoomDoor toDoor) {
        links.add(link);
        for (LayoutBox box : link.boxes()) {
            taken.add(new Taken(box, null));
        }
        if (link.from() != null) {
            link.from().door(fromDoor, link);
        }
        if (link.to() != null) {
            link.to().door(toDoor, link);
        }
    }

    /** A piece right behind a door of a room that no corridor starts at. */
    void cap(FittedPiece piece) {
        caps.add(piece);
        taken.add(new Taken(piece.box(), null));
    }

    /** The hand-built pieces between the rooms. */
    List<FittedPiece> passages() {
        return links.stream().flatMap(link -> link.parts().stream()).map(DungeonLink.Part::piece).toList();
    }

    List<FittedPiece> caps() {
        return caps;
    }

    /** An object of the pack that stands in a room. */
    void stand(Standing object) {
        standing.add(object);
    }

    List<DungeonRoom> rooms() {
        return rooms;
    }

    List<DungeonLink> links() {
        return links;
    }

    /** Everything that is dug: rooms, the steps of the passages and the caps of doors. */
    List<LayoutBox> boxes() {
        List<LayoutBox> boxes = new ArrayList<>();
        rooms.forEach(room -> boxes.add(room.box()));
        links.forEach(link -> boxes.addAll(link.boxes()));
        caps.forEach(cap -> boxes.add(cap.box()));
        return boxes;
    }

    List<Standing> standing() {
        return standing;
    }

    DungeonLink entrance() {
        return links.isEmpty() || links.getFirst().kind() != DungeonLink.Kind.ENTRANCE ? null : links.getFirst();
    }

    /**
     * @param front the side its front faces
     * @param y     the first layer above the floor
     */
    record Standing(PieceDraw.Option option, int x, int y, int z, BlockFace front) {
    }

    /** @param room null for a corridor */
    private record Taken(LayoutBox box, DungeonRoom room) {
    }
}
