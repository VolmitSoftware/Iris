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
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.PlacedStructurePiece;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The rooms, corridors and stairs of a planned dungeon. Nothing of the plan changes any more once this is made. */
record DungeonDrawing(DungeonSetting set, DungeonMap map, int surface, boolean topped, List<CaveWorks.Mouth> mouths, long seed) implements SiteDrawing {
    private static final String KEY = KEY_PREFIX + "dungeon";

    @Override
    public Drawn draw(IrisData data, List<PlacedStructurePiece> placed) {
        return new DungeonMason(set, map, surface, topped, seed).build(data, placed, KEY, mouths);
    }

    @Override
    public LayoutBounds ways() {
        return mouths.stream().map(CaveWorks.Mouth::columns).reduce(LayoutBounds::union).orElse(null);
    }

    @Override
    public List<Integer> floors() {
        return map.rooms().stream().map(DungeonRoom::floor).distinct().sorted(Comparator.reverseOrder()).toList();
    }

    @Override
    public List<Place> places() {
        List<Place> places = new ArrayList<>();
        for (DungeonRoom room : map.rooms()) {
            RoomDoor door = room.doors().containsKey(room.entry()) || room.doors().isEmpty() ? room.entry() : room.doors().keySet().iterator().next();
            Spread spread = room.doors().containsKey(door) ? room.doors().get(door).spread(room) : set.spread;
            BlockFace side = door.side();
            String kind = room.isBuilt() ? room.design().getShape().name() : room.object().key();
            String name = "room %d %s%s %dx%dx%d zone %.2f".formatted(places.size() + 1, kind, room.isEnd() ? " end" : "", room.walls().width() - 2, room.walls().depth() - 2, room.height(), room.zone());
            places.add(new Place(name, false, room.box().columns(), room.box().minY(), room.box().maxY(), room.doorX(door, spread) - 2 * side.stepX(), room.floor(door),
                    room.doorZ(door, spread) - 2 * side.stepZ(), side.opposite()));
        }
        for (DungeonLink link : map.links()) {
            if (link.kind() == DungeonLink.Kind.ENTRANCE) {
                continue;
            }
            List<LayoutBox> boxes = link.boxes();
            LayoutBounds columns = boxes.getFirst().columns();
            for (LayoutBox box : boxes) {
                columns = columns.union(box.columns());
            }
            DungeonLink.Step first = link.steps().getFirst();
            places.add(new Place("corridor %d %s zone %.2f".formatted(places.size() + 1 - map.rooms().size(), link.kind(), link.zone()), true, columns,
                    boxes.stream().mapToInt(LayoutBox::minY).min().orElseThrow(), boxes.stream().mapToInt(LayoutBox::maxY).max().orElseThrow(), first.x(), first.floor(), first.z(), first.ahead()));
        }
        return places;
    }

    @Override
    public List<LayoutBox> boxes() {
        List<LayoutBox> boxes = new ArrayList<>();
        map.rooms().forEach(room -> boxes.add(room.box()));
        map.links().forEach(link -> boxes.addAll(link.boxes()));
        return boxes;
    }
}
