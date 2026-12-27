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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.PlacedStructurePiece;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * What is dug around the pieces of a planned assembly and fills their doors.
 *
 * @param ground the ground of a column as it is planned
 */
record AssemblyDrawing(AssemblySetting set, List<FittedPiece> pieces, List<FittedPiece> caps, IntBinaryOperator ground, long seed) implements SiteDrawing {
    private static final String KEY = KEY_PREFIX + "assembly";

    @Override
    public Drawn draw(IrisData data, List<PlacedStructurePiece> placed) {
        return new AssemblyMason(this).build(data, placed, KEY);
    }

    @Override
    public List<Integer> floors() {
        return !set.layout.isBuried() ? List.of() : pieces.stream().map(FittedPiece::floor).distinct().sorted(Comparator.reverseOrder()).toList();
    }

    @Override
    public List<Place> places() {
        List<Place> places = new ArrayList<>();
        for (FittedPiece piece : pieces) {
            PieceDoor door = piece.doors().stream().filter(each -> !each.isFlat()).min(Comparator.comparingInt(PieceDoor::y)).orElse(null);
            LayoutBox box = piece.box();
            places.add(new Place("piece %d %s".formatted(places.size() + 1, piece.option().key()), false, box.columns(), box.minY(), box.maxY(),
                    door == null ? piece.x() : door.middleX() - 2 * door.side().stepX(), piece.floor(),
                    door == null ? piece.z() : door.middleZ() - 2 * door.side().stepZ(), door == null ? piece.front().opposite() : door.side().opposite()));
        }
        return places;
    }

    @Override
    public List<LayoutBox> boxes() {
        return pieces.stream().map(FittedPiece::box).toList();
    }
}
