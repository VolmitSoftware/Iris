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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Finds the part of the space under a roof that is high enough to be a floor of its own. */
final class AtticSearch {
    /** Blocks over its floor people need everywhere. */
    private static final int HEADROOM = 2;
    /** Blocks over its floor it has under the ridge. */
    private static final int HIGHEST = 4;
    /** From its floor to its ceiling where windows stand out of the slopes. */
    private static final int WITH_DORMERS = 5;
    /** The least width of its floor. */
    private static final int NARROWEST = 3;
    private static final Set<RoofShape> SLOPED = EnumSet.of(RoofShape.GABLE, RoofShape.GAMBREL, RoofShape.HIP, RoofShape.MANSARD);

    /** The floor and the box its walls stand in. */
    record Found(StoreyPlan storey, BuildingWing walls) {
    }

    /** Takes the blocks of a roof that is only measured. */
    private static final class Nowhere implements BuildSite {
        @Override
        public boolean has(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isUncut(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean put(int x, int y, int z, BuildBlock block) {
            return true;
        }

        @Override
        public void remove(int x, int y, int z) {
        }

        @Override
        public void clear(int x, int y, int z) {
        }

        @Override
        public void spare(int x, int y, int z) {
        }

        @Override
        public void corners(List<int[]> tops) {
        }

        @Override
        public void anchor(String name, int x, int y, int z, BlockFace facing) {
        }

        @Override
        public boolean holds(ProceduralCondition condition) {
            return false;
        }

        @Override
        public BuildBox parent() {
            return null;
        }
    }

    private AtticSearch() {
    }

    /** The attic over the main wing; null where its roof is too low or too narrow for one. */
    static Found find(BuildingSizes sizes, BuildingStyle style, BuildingOutline outline) {
        int storeys = outline.main().storeys();
        RoofStyle look = style.roofOf(outline.main(), outline);
        if (storeys < outline.storeys() || !outline.main().isSquare() || !SLOPED.contains(look.shape())) {
            return null;
        }
        int floorY = sizes.raise() - 1 + storeys * sizes.storeyHeight();
        List<BuildingWing> standing = BuildingPlan.wingsUnderRoof(outline, sizes, storeys - 1);
        List<BuildingWing> level = standing.stream().filter(wing -> wing.storeys() == storeys && !wing.isAddition()).toList();
        RoofDrawing roof = new RoofDrawing(new Mason(new Nowhere()), sizes.plot(), look);
        for (BuildingWing wing : level) {
            roof.add(BuildingDrawing.roofOf(wing, standing, level, floorY + 1));
        }
        roof.draw((x, y, z) -> false);

        FloorGrid under = WallLayers.shellOf(sizes.plot(), standing);
        FloorGrid low = FloorGrid.over(under, 0);
        under.each((x, z, value) -> low.set(x, z, value == StoreyPlan.INSIDE && !outline.isBuiltAgainst(x, z) && roof.undersideY(x, z) > floorY + HEADROOM ? 0 : 1));
        BuildingWing walls = highPart(level.getFirst(), low);
        if (walls == null) {
            return null;
        }
        int highest = 0;
        for (int x = walls.minX() + 1; x < walls.maxX(); x++) {
            for (int z = walls.minZ() + 1; z < walls.maxZ(); z++) {
                highest = Math.max(highest, roof.undersideY(x, z) - floorY - 1);
            }
        }
        if (highest < HIGHEST) {
            return null;
        }
        List<BuildingWing> box = List.of(walls);
        StoreyPlan attic = new StoreyPlan(storeys, floorY, Math.min(sizes.dormers() ? Math.max(WITH_DORMERS, sizes.storeyHeight()) : sizes.storeyHeight(), highest + 1), WallLayers.shellOf(sizes.plot(), box), BayLines.of(BuildingFootprint.RECTANGLE, box, sizes.bay()));
        return new Found(attic, walls);
    }

    /** What is left of a box once the sides with the most low spots along them are taken off one by one; null when that is too little. */
    private static BuildingWing highPart(BuildingWing box, FloorGrid low) {
        int minX = box.minX();
        int minZ = box.minZ();
        int maxX = box.maxX();
        int maxZ = box.maxZ();
        while (maxX - minX > NARROWEST && maxZ - minZ > NARROWEST) {
            double west = lowPart(low, minX + 1, minZ + 1, minX + 1, maxZ - 1);
            double east = lowPart(low, maxX - 1, minZ + 1, maxX - 1, maxZ - 1);
            double north = lowPart(low, minX + 1, minZ + 1, maxX - 1, minZ + 1);
            double south = lowPart(low, minX + 1, maxZ - 1, maxX - 1, maxZ - 1);
            double most = Math.max(Math.max(west, east), Math.max(north, south));
            if (most == 0) {
                return lowPart(low, minX + 1, minZ + 1, maxX - 1, maxZ - 1) > 0 ? null
                        : BuildingWing.main(minX, minZ, maxX, maxZ, box.storeys() + 1, box.ridgeEastWest());
            }
            if (most == west) {
                minX++;
            } else if (most == east) {
                maxX--;
            } else if (most == north) {
                minZ++;
            } else {
                maxZ--;
            }
        }
        return null;
    }

    /** How much of a stretch is too low, from 0 to 1. */
    private static double lowPart(FloorGrid low, int minX, int minZ, int maxX, int maxZ) {
        int found = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                found += low.get(x, z);
            }
        }
        return found / (double) ((maxX - minX + 1) * (maxZ - minZ + 1));
    }
}
