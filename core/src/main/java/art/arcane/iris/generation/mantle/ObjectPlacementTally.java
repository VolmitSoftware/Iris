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

package art.arcane.iris.generation.mantle;

/** How many biome and region placers each scope checked and triggered in one chunk, and what they placed. */
final class ObjectPlacementTally {
    enum Scope {
        BIOME_SURFACE("biome-surface", "biomeSurface"),
        BIOME_CAVE("biome-cave", "biomeCave"),
        REGION_SURFACE("region-surface", "regionSurface"),
        REGION_CAVE("region-cave", "regionCave");

        private final String key;
        private final String traceName;

        Scope(String key, String traceName) {
            this.key = key;
            this.traceName = traceName;
        }

        String key() {
            return key;
        }
    }

    private final int[] checked = new int[Scope.values().length];
    private final int[] triggered = new int[Scope.values().length];
    private final ObjectPlacementCounts objects = new ObjectPlacementCounts();

    void checked(Scope scope) {
        checked[scope.ordinal()]++;
    }

    void triggered(Scope scope) {
        triggered[scope.ordinal()]++;
    }

    void add(ObjectPlacementCounts counts) {
        objects.add(counts);
    }

    void failed() {
        objects.failed();
    }

    String describe() {
        StringBuilder description = new StringBuilder();
        for (Scope scope : Scope.values()) {
            description.append(' ').append(scope.traceName).append("PlacersChecked=").append(checked[scope.ordinal()])
                    .append(' ').append(scope.traceName).append("PlacersTriggered=").append(triggered[scope.ordinal()]);
        }
        return description.append(objects.describe()).toString();
    }
}
