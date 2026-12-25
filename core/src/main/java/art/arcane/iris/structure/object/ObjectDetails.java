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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a baked object carries besides its blocks, all in the positions its blocks use.
 *
 * @param origin   where the recipe's origin is: the middle of the first layer above the ground; null for a saved object, which has none
 * @param fixtures what blocks hold
 * @param cleared  positions that have to end up empty, carving terrain when needed, each listed once
 * @param anchors  named spots hosts line up with
 * @param shaped   whether some of its blocks have a shape or a side, so it only turns by quarters
 */
public record ObjectDetails(IrisBlockVector origin, Map<IrisBlockVector, ObjectFixture> fixtures,
                            List<IrisBlockVector> cleared, List<ObjectAnchor> anchors, boolean shaped) {
    public ObjectDetails {
        fixtures = Map.copyOf(fixtures);
        cleared = List.copyOf(cleared);
        anchors = List.copyOf(anchors);
    }

    public ObjectAnchor anchor(String name) {
        for (ObjectAnchor anchor : anchors) {
            if (anchor.name().equals(name)) {
                return anchor;
            }
        }
        return null;
    }

    /** These details for blocks that were all moved by {@code offset}. */
    ObjectDetails moved(IrisBlockVector offset) {
        Map<IrisBlockVector, ObjectFixture> held = new HashMap<>();
        fixtures.forEach((position, fixture) -> held.put(moved(position, offset), fixture));
        return new ObjectDetails(origin == null ? null : moved(origin, offset), held,
                cleared.stream().map(position -> moved(position, offset)).toList(),
                anchors.stream().map(anchor -> new ObjectAnchor(anchor.name(), moved(anchor.position(), offset), anchor.facing())).toList(), shaped);
    }

    private static IrisBlockVector moved(IrisBlockVector position, IrisBlockVector offset) {
        return new IrisBlockVector(position.getX() + offset.getX(), position.getY() + offset.getY(), position.getZ() + offset.getZ());
    }
}
