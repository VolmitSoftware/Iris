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

import java.util.ArrayList;
import java.util.List;

/** Every spot along the roads and around the square of a town where something can face them. */
final class TownFrontage {
    private final List<Spot> spots = new ArrayList<>();

    /**
     * @param radius how far out the town spreads, which is where its last zone ends
     * @param rest   how many blocks at the end of the roads out of the town are left out
     */
    TownFrontage(TownRoads roads, TownSquare square, double radius, int rest) {
        int around = (int) Math.ceil(2 * Math.PI * square.radius());
        for (int index = 0; index < around && square.radius() >= 1; index++) {
            double angle = 2 * Math.PI * index / around;
            double edge = square.edge(angle);
            spots.add(new Spot(null, index, square.x() + Math.cos(angle) * edge, square.z() + Math.sin(angle) * edge,
                    Math.cos(angle), Math.sin(angle), square.level(), edge, Math.min(1, edge / radius)));
        }
        for (TownRoad road : roads.roads()) {
            int last = road.length() - 1 - (road.leaves() ? rest : 0);
            for (int sample = 0; sample <= last; sample++) {
                double away = square.distance(road.x(sample), road.z(sample));
                if (away <= square.radius() + road.width()) {
                    continue;
                }
                double[] heading = road.heading(sample);
                for (int side = -1; side <= 1; side += 2) {
                    spots.add(new Spot(road, sample, road.x(sample), road.z(sample), -heading[1] * side, heading[0] * side,
                            road.height(sample), away, Math.min(1, away / radius)));
                }
            }
        }
    }

    List<Spot> spots() {
        return spots;
    }

    /**
     * @param road     the road it is on; null for the square
     * @param x        a position on the road
     * @param outX     the way from the road to what faces it, one block long
     * @param level    the height of the road
     * @param distance how far it is from the middle of the square, in blocks
     * @param zone     the same from 0 to 1 at the edge of the town
     */
    record Spot(TownRoad road, int sample, double x, double z, double outX, double outZ, int level, double distance, double zone) {
        /** Whether a plot can lie square to the road here. */
        boolean isSquare() {
            return road == null || road.runsAlong(sample);
        }
    }
}
