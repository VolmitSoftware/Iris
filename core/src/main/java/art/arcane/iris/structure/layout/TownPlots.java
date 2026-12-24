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
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.TownFrontage.Spot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Finds level, dry land beside the roads of a town, and keeps what stands there apart. */
final class TownPlots {
    /** How deep a plot is cut into a slope, or how high it is filled, at most. */
    static final int MAX_CUT = 3;
    /** How far everything stays from water. */
    static final int SHORE = 4;
    private static final int MAX_ROAD = 12;

    private final LayoutTerrain terrain;
    private final LayoutObjections objections;
    private final TownMap map;
    private final TownRoads roads;
    private final LayoutBounds room;
    private final int shore;
    private final List<LayoutBounds> taken = new ArrayList<>();

    /**
     * @param room  where plots may lie
     * @param shore how far they keep from water and from the edge of it; what is more than {@link #SHORE} they also keep from land that does not suit
     */
    TownPlots(LayoutContext context, TownMap map, TownRoads roads, LayoutBounds room, int shore) {
        this.terrain = context.terrain();
        this.objections = context.objections();
        this.map = map;
        this.roads = roads;
        this.room = room;
        this.shore = shore;
    }

    /**
     * Land of a size that faces the road from a spot; null when there is none.
     *
     * @param setback how many columns lie between the plot and the road; 0 puts it right at the road
     * @param push    how many more there may be where the land next to the road does not do
     * @param gap     how many free columns are kept to every other plot
     * @param cut     how far its ground may be moved, in blocks
     */
    TownPlot facing(Spot spot, PieceSize size, int setback, int push, int gap, int cut) {
        BlockFace front = front(spot);
        int x = (int) Math.round(spot.x());
        int z = (int) Math.round(spot.z());
        int beside = 0;
        while (beside <= MAX_ROAD && isWay(x - front.stepX() * beside, z - front.stepZ() * beside)) {
            beside++;
        }
        int roadX = x - front.stepX() * (beside - 1);
        int roadZ = z - front.stepZ() * (beside - 1);
        if (beside > MAX_ROAD || !isWay(roadX, roadZ)) {
            return null;
        }
        int roadY = roads.level(roadX, roadZ);
        int reach = frontReach(size.footprint(0, 0, front), front);
        for (int steps = 0; steps <= setback + push; steps++) {
            if (steps > 0 && !isPath(roadX - front.stepX() * steps, roadZ - front.stepZ() * steps)) {
                return null;
            }
            if (steps < setback) {
                continue;
            }
            int middleX = roadX - front.stepX() * (steps + 1 + reach);
            int middleZ = roadZ - front.stepZ() * (steps + 1 + reach);
            LayoutBounds bounds = size.footprint(middleX, middleZ, front);
            if (!isFree(bounds, gap) || setback > 0 && touchesWay(bounds.grown(1))) {
                continue;
            }
            int[] levels = levels(bounds, cut);
            if (levels == null) {
                continue;
            }
            int lowest = Math.max(levels[0], roadY - steps);
            int highest = Math.min(levels[1], roadY + steps);
            if (lowest > highest) {
                objections.add(LayoutRefusal.TOO_STEEP);
            } else {
                return new TownPlot(bounds, middleX, Math.clamp(levels[2], lowest, highest), middleZ, front,
                        roadX - front.stepX() * steps, roadZ - front.stepZ() * steps, steps, roadY);
            }
        }
        return null;
    }

    /** The land behind a plot, as deep as fits; null when that is less than {@code least}. */
    LayoutBounds behind(TownPlot plot, int depth, int least) {
        LayoutBounds house = plot.bounds();
        for (int deep = depth; deep >= least; deep--) {
            LayoutBounds bounds = switch (plot.front()) {
                case NORTH -> new LayoutBounds(house.minX() - 1, house.maxZ() + 1, house.maxX() + 1, house.maxZ() + deep);
                case EAST -> new LayoutBounds(house.minX() - deep, house.minZ() - 1, house.minX() - 1, house.maxZ() + 1);
                case WEST -> new LayoutBounds(house.maxX() + 1, house.minZ() - 1, house.maxX() + deep, house.maxZ() + 1);
                default -> new LayoutBounds(house.minX() - 1, house.minZ() - deep, house.maxX() + 1, house.minZ() - 1);
            };
            int[] levels = isFree(bounds, 0) ? levels(bounds, MAX_CUT) : null;
            if (levels != null && plot.y() >= levels[0] && plot.y() <= levels[1]) {
                return bounds;
            }
        }
        return null;
    }

    /** Takes a plot and the way from it to its road. */
    void take(TownPlot plot, TownUse use) {
        take(plot.bounds(), use);
        for (int away = 0; away < plot.steps(); away++) {
            map.use(plot.pathX(away), plot.pathZ(away), TownUse.PATH);
        }
    }

    /** Keeps the row before a plot free, as the door may be anywhere along it. */
    void clearFront(TownPlot plot) {
        LayoutBounds land = plot.bounds();
        for (int x = land.minX(); x <= land.maxX(); x++) {
            for (int z = land.minZ(); z <= land.maxZ(); z++) {
                int beforeX = x + plot.front().stepX();
                int beforeZ = z + plot.front().stepZ();
                if (map.at(beforeX, beforeZ) == TownUse.FREE) {
                    map.use(beforeX, beforeZ, TownUse.PATH);
                }
            }
        }
    }

    void take(LayoutBounds bounds, TownUse use) {
        taken.add(bounds);
        map.use(bounds, use);
    }

    /** Gives back a plot and the way to it. */
    void free(TownPlot plot) {
        taken.remove(plot.bounds());
        map.use(plot.bounds(), TownUse.FREE);
        for (int away = 0; away < plot.steps(); away++) {
            map.use(plot.pathX(away), plot.pathZ(away), TownUse.FREE);
        }
    }

    private static BlockFace front(Spot spot) {
        return Math.abs(spot.outX()) >= Math.abs(spot.outZ())
                ? spot.outX() > 0 ? BlockFace.WEST : BlockFace.EAST
                : spot.outZ() > 0 ? BlockFace.NORTH : BlockFace.SOUTH;
    }

    private static int frontReach(LayoutBounds centered, BlockFace front) {
        return switch (front) {
            case NORTH -> -centered.minZ();
            case EAST -> centered.maxX();
            case WEST -> -centered.minX();
            default -> centered.maxZ();
        };
    }

    private boolean isWay(int x, int z) {
        TownUse use = map.at(x, z);
        return use == TownUse.ROAD || use == TownUse.SQUARE;
    }

    private boolean isPath(int x, int z) {
        return map.at(x, z) == TownUse.FREE && !terrain.isWater(x, z);
    }

    private boolean isFree(LayoutBounds bounds, int gap) {
        for (LayoutBounds other : taken) {
            if (other.intersects(bounds, gap)) {
                return false;
            }
        }
        return room.contains(bounds.grown(shore)) && map.isFree(bounds);
    }

    private boolean touchesWay(LayoutBounds around) {
        for (int x = around.minX(); x <= around.maxX(); x++) {
            if (isWay(x, around.minZ()) || isWay(x, around.maxZ())) {
                return true;
            }
        }
        for (int z = around.minZ(); z <= around.maxZ(); z++) {
            if (isWay(around.minX(), z) || isWay(around.maxX(), z)) {
                return true;
            }
        }
        return false;
    }

    /** The lowest and the highest height the columns can be levelled at, and the one that moves least; null when wet or too steep. */
    private int[] levels(LayoutBounds bounds, int cut) {
        LayoutBounds beside = bounds.grown(shore - SHORE);
        if (!terrain.suits(beside)) {
            objections.add(terrain.objection(beside));
            return null;
        }
        LayoutBounds around = bounds.grown(shore);
        int[] corners = {terrain.ground(bounds.minX(), bounds.minZ()), terrain.ground(bounds.maxX(), bounds.minZ()),
                terrain.ground(bounds.minX(), bounds.maxZ()), terrain.ground(bounds.maxX(), bounds.maxZ())};
        if (Arrays.stream(corners).max().orElse(0) - Arrays.stream(corners).min().orElse(0) > 2 * cut) {
            objections.add(LayoutRefusal.TOO_STEEP);
            return null;
        }
        int[] heights = new int[bounds.width() * bounds.depth()];
        int count = 0;
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                if (terrain.isWater(x, z)) {
                    objections.add(LayoutRefusal.WATER);
                    return null;
                }
                if (bounds.contains(x, z)) {
                    heights[count++] = terrain.ground(x, z);
                }
            }
        }
        Arrays.sort(heights);
        int lowest = heights[heights.length - 1] - cut;
        int highest = heights[0] + cut;
        if (lowest > highest) {
            objections.add(LayoutRefusal.TOO_STEEP);
            return null;
        }
        return new int[]{lowest, highest, Math.clamp(heights[heights.length / 2], lowest, highest)};
    }
}
