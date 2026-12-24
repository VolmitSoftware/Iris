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
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Draws the outline of a building of one piece, with a stair turret and a lean-to against it where the plot has room for them. */
final class OnePieceOutline {
    private static final int TURRET = 5;
    /** Blocks a lean-to reaches out from the wall it leans on. */
    private static final int LEAN_TO = 4;
    private static final int SHORTEST = 5;
    private static final int LEAST_SQUARE = 7;
    /** The smallest round or eight-sided main part with straight walls long enough to build against. */
    private static final int LEAST_ROUND = 9;
    private static final BlockFace[] SIDES = {BlockFace.EAST, BlockFace.WEST, BlockFace.NORTH};

    private final BuildingFootprint footprint;
    private final BuildingSizes sizes;
    private final RoofStyle roof;
    private final RNG rng;
    private final PlanShape shape;

    private OnePieceOutline(BuildingFootprint footprint, BuildingSizes sizes, RoofStyle roof, RNG rng) {
        this.footprint = footprint;
        this.sizes = sizes;
        this.roof = roof;
        this.rng = rng;
        this.shape = footprint.shape();
    }

    static BuildingOutline draw(BuildingFootprint footprint, BuildingSizes sizes, RoofStyle roof, RNG rng) {
        return new OnePieceOutline(footprint, sizes, roof, rng).draw();
    }

    private BuildingOutline draw() {
        BuildBox left = sizes.walls();
        BlockFace turret = sizes.turret() ? sideFor(TURRET - 1, left, null) : null;
        left = turret == null ? left : without(left, turret, TURRET - 1);
        BlockFace leanTo = sizes.leanTo() ? sideFor(LEAN_TO, left, turret) : null;
        left = leanTo == null ? left : without(left, leanTo, LEAN_TO);
        BuildBox walls = shape == PlanShape.SQUARE ? left : middle(left);
        BuildingWing main = BuildingWing.main(walls, sizes.storeys(), roof.ridgeEastWest(walls.width(), walls.depth()), shape);
        List<BuildingWing> wings = new ArrayList<>(List.of(main));
        List<BuildingOutline.Joint> joints = new ArrayList<>();
        if (turret != null) {
            addTurret(main, turret, wings, joints);
        }
        if (leanTo != null) {
            addLeanTo(main, leanTo, wings, joints);
        }
        return new BuildingOutline(footprint, List.copyOf(wings), 0, null, List.copyOf(joints));
    }

    /** The side that leaves the main part widest when something reaching out {@code reach} blocks stands there; null when none has room. */
    private BlockFace sideFor(int reach, BuildBox walls, BlockFace taken) {
        List<BlockFace> best = new ArrayList<>();
        int widest = shape == PlanShape.SQUARE ? LEAST_SQUARE : LEAST_ROUND;
        for (BlockFace side : SIDES) {
            BuildBox left = without(walls, side, reach);
            int narrow = Math.min(left.width(), left.depth());
            if (side == taken || narrow < widest || reach == LEAN_TO && !hasWallFor(side, left)) {
                continue;
            }
            if (narrow > widest) {
                best.clear();
                widest = narrow;
            }
            best.add(side);
        }
        return best.isEmpty() ? null : best.get(rng.i(best.size()));
    }

    /** Whether a lean-to's roof ends against wall there. A building of one floor has that only under the ends of its ridge. */
    private boolean hasWallFor(BlockFace side, BuildBox main) {
        if (sizes.storeys() > 1) {
            return true;
        }
        boolean gable = shape == PlanShape.SQUARE && (roof.shape() == RoofShape.GABLE || roof.shape() == RoofShape.GAMBREL);
        boolean eastWest = roof.ridgeEastWest(main.width(), main.depth());
        return gable && eastWest == (side != BlockFace.NORTH) && (eastWest ? main.depth() : main.width()) >= SHORTEST + 4;
    }

    private static BuildBox without(BuildBox walls, BlockFace side, int blocks) {
        return new BuildBox(walls.minX() + (side == BlockFace.WEST ? blocks : 0), 0, walls.minZ() + (side == BlockFace.NORTH ? blocks : 0),
                walls.maxX() - (side == BlockFace.EAST ? blocks : 0), 0, walls.maxZ());
    }

    private static BuildBox middle(BuildBox walls) {
        int size = Math.min(walls.width(), walls.depth());
        int minX = walls.minX() + (walls.width() - size) / 2;
        return new BuildBox(minX, 0, walls.maxZ() - size + 1, minX + size - 1, 0, walls.maxZ());
    }

    private void addTurret(BuildingWing main, BlockFace side, List<BuildingWing> wings, List<BuildingOutline.Joint> joints) {
        boolean behind = side == BlockFace.NORTH;
        int first = behind ? main.minX() : main.minZ();
        int last = behind ? main.maxX() : main.maxZ() - 1;
        int along = Math.floorDiv(first + (behind ? main.maxX() : main.maxZ()), 2);
        if (main.isSquare()) {
            int[] spots = {first + TURRET / 2, last - TURRET / 2, along};
            along = spots[rng.i(spots.length)];
        }
        PlanShape round = main.isSquare() && rng.nextBoolean() ? PlanShape.SQUARE : PlanShape.ROUND;
        BuildBox walls = against(main, side, along - TURRET / 2, along + TURRET / 2, TURRET - 1, 0);
        wings.add(BuildingWing.addition(walls, main.storeys() + 1, round, BuildingWing.Kind.TURRET, side.opposite()));
        joints.add(joint(main, side, along, main.storeys()));
    }

    private void addLeanTo(BuildingWing main, BlockFace side, List<BuildingWing> wings, List<BuildingOutline.Joint> joints) {
        boolean behind = side == BlockFace.NORTH;
        int first = behind ? main.minX() : main.minZ();
        int blocks = behind ? main.width() : main.depth();
        // Under a gable it stays clear of the low ends of the roof; elsewhere it stands back from the front.
        int margin = main.storeys() == 1 ? 4 : main.isSquare() ? 1 : 2;
        int length = Math.max(SHORTEST, blocks - margin - rng.i(3));
        int start = first + (blocks - length) / 2;
        if (main.storeys() > 1 && main.isSquare() && !behind) {
            start = first + rng.i(blocks - length);
        }
        BuildBox walls = against(main, side, start, start + length - 1, LEAN_TO, main.isSquare() ? 0 : main.width() / 2);
        wings.add(BuildingWing.addition(walls, 1, PlanShape.SQUARE, BuildingWing.Kind.LEAN_TO, side.opposite()));
        joints.add(joint(main, side, main.isSquare() ? start + length / 2 : Math.floorDiv(first + first + blocks - 1, 2), 1));
    }

    /** A box beside the main part from one spot along its wall to another, going {@code inside} blocks into it. */
    private static BuildBox against(BuildingWing main, BlockFace side, int from, int to, int reach, int inside) {
        return switch (side) {
            case EAST -> new BuildBox(main.maxX() - inside, 0, from, main.maxX() + reach, 0, to);
            case WEST -> new BuildBox(main.minX() - reach, 0, from, main.minX() + inside, 0, to);
            default -> new BuildBox(from, 0, main.minZ() - reach, to, 0, main.minZ() + inside);
        };
    }

    private static BuildingOutline.Joint joint(BuildingWing main, BlockFace side, int along, int storeys) {
        return switch (side) {
            case EAST -> new BuildingOutline.Joint(main.maxX(), along, side, storeys);
            case WEST -> new BuildingOutline.Joint(main.minX(), along, side, storeys);
            default -> new BuildingOutline.Joint(along, main.minZ(), side, storeys);
        };
    }
}
