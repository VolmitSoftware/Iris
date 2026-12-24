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

import java.util.List;

/**
 * The wings of a building, the first being the main one. Wings that touch share a line of wall.
 *
 * @param doorWing the wing whose south wall has the front door
 * @param court    the open court inside, walls of the wings around it not included; null for none
 * @param joints   where turrets and lean-tos open into the main wing
 */
record BuildingOutline(BuildingFootprint footprint, List<BuildingWing> wings, int doorWing, BuildBox court, List<Joint> joints) {
    /**
     * A block of the main wing's wall with something built against its outside.
     *
     * @param out     the side the other room is on
     * @param storeys how many floors the two share
     */
    record Joint(int x, int z, BlockFace out, int storeys) {
    }

    /** The narrowest a wing can be: walls and three blocks of room. */
    static final int NARROWEST = 5;
    private static final int SMALLEST_NOTCH = 3;
    private static final double LOWER_WING_CHANCE = 0.5;

    /**
     * The outline of {@code footprint} on the walls' box; one that does not fit gives a rectangle.
     *
     * @param wingStoreys the floors of the side wings; null makes them as tall as the main wing or one lower
     */
    static BuildingOutline draw(BuildingFootprint footprint, BuildingSizes sizes, Integer wingStoreys, RoofStyle roof, RNG rng) {
        BuildBox walls = sizes.walls();
        int storeys = sizes.storeys();
        int width = walls.width();
        int depth = walls.depth();
        BuildingFootprint fitting = switch (footprint) {
            case L -> width >= NARROWEST + SMALLEST_NOTCH && depth >= NARROWEST + SMALLEST_NOTCH ? footprint : BuildingFootprint.RECTANGLE;
            case T -> width >= NARROWEST + 2 * SMALLEST_NOTCH && depth >= NARROWEST + SMALLEST_NOTCH ? footprint : BuildingFootprint.RECTANGLE;
            case U -> width >= 2 * NARROWEST + SMALLEST_NOTCH && depth >= NARROWEST + SMALLEST_NOTCH ? footprint : BuildingFootprint.RECTANGLE;
            case COURTYARD -> width >= 2 * NARROWEST + SMALLEST_NOTCH && depth >= 2 * NARROWEST + SMALLEST_NOTCH ? footprint : BuildingFootprint.RECTANGLE;
            case RECTANGLE, OCTAGON, ROUND -> footprint;
        };
        return switch (fitting) {
            case RECTANGLE, OCTAGON, ROUND -> OnePieceOutline.draw(fitting, sizes, roof, rng);
            case L -> corner(walls, storeys, wingStoreys, rng);
            case T -> middle(walls, storeys, wingStoreys, roof.ridge() != RoofRidge.FRONT_TO_BACK, rng);
            case U -> horseshoe(walls, storeys, wingStoreys, rng);
            case COURTYARD -> ring(walls, storeys, wingStoreys, rng);
        };
    }

    private static BuildingOutline corner(BuildBox walls, int storeys, Integer wingStoreys, RNG rng) {
        int wingWidth = share(walls.width(), SMALLEST_NOTCH, 0.38, 0.52, rng);
        int mainDepth = mainDepth(walls.depth(), wingWidth, storeys, wingStoreys, rng);
        boolean east = rng.nextBoolean();
        int seam = walls.minZ() + mainDepth - 1;
        BuildingWing main = BuildingWing.main(walls.minX(), walls.minZ(), walls.maxX(), seam, storeys, true);
        BuildingWing wing = BuildingWing.side(east ? walls.maxX() - wingWidth + 1 : walls.minX(), seam,
                east ? walls.maxX() : walls.minX() + wingWidth - 1, walls.maxZ(), floors(storeys, wingStoreys, rng), true, false);
        boolean doorInCorner = walls.width() - wingWidth >= 4 || rng.nextBoolean();
        return new BuildingOutline(BuildingFootprint.L, List.of(main, wing), doorInCorner ? 0 : 1, null, List.of());
    }

    private static BuildingOutline middle(BuildBox walls, int storeys, Integer wingStoreys, boolean ridgeEastWest, RNG rng) {
        int wingWidth = share(walls.width(), 2 * SMALLEST_NOTCH, 0.3, 0.45, rng);
        if ((walls.width() - wingWidth) % 2 != 0) {
            wingWidth += wingWidth + 1 <= walls.width() - 2 * SMALLEST_NOTCH ? 1 : -1;
        }
        wingWidth = Math.max(NARROWEST, wingWidth);
        int mainDepth = mainDepth(walls.depth(), wingWidth, storeys, wingStoreys, rng);
        int minX = walls.minX() + (walls.width() - wingWidth) / 2;
        boolean forward = isTower(storeys, wingStoreys) || rng.nextDouble() < 0.6;
        int seam = forward ? walls.minZ() + mainDepth - 1 : walls.maxZ() - mainDepth + 1;
        BuildingWing main = BuildingWing.main(walls.minX(), forward ? walls.minZ() : seam, walls.maxX(), forward ? seam : walls.maxZ(),
                storeys, ridgeEastWest);
        BuildingWing wing = BuildingWing.side(minX, forward ? seam : walls.minZ(), minX + wingWidth - 1, forward ? walls.maxZ() : seam,
                floors(storeys, wingStoreys, rng), forward, !forward);
        return new BuildingOutline(BuildingFootprint.T, List.of(main, wing), forward ? 1 : 0, null, List.of());
    }

    private static BuildingOutline horseshoe(BuildBox walls, int storeys, Integer wingStoreys, RNG rng) {
        int widest = (walls.width() - SMALLEST_NOTCH) / 2;
        int wingWidth = Math.clamp((int) Math.round(walls.width() * rng.d(0.28, 0.36)), NARROWEST, widest);
        int seam = walls.minZ() + mainDepth(walls.depth(), wingWidth, storeys, wingStoreys, rng) - 1;
        int sideStoreys = floors(storeys, wingStoreys, rng);
        return new BuildingOutline(BuildingFootprint.U, List.of(
                BuildingWing.main(walls.minX(), walls.minZ(), walls.maxX(), seam, storeys, true),
                BuildingWing.side(walls.minX(), seam, walls.minX() + wingWidth - 1, walls.maxZ(), sideStoreys, true, false),
                BuildingWing.side(walls.maxX() - wingWidth + 1, seam, walls.maxX(), walls.maxZ(), sideStoreys, true, false)), 0, null, List.of());
    }

    private static BuildingOutline ring(BuildBox walls, int storeys, Integer wingStoreys, RNG rng) {
        int widestX = (walls.width() - SMALLEST_NOTCH) / 2;
        int widestZ = (walls.depth() - SMALLEST_NOTCH) / 2;
        int sideWidth = Math.clamp((int) Math.round(walls.width() * 0.27), NARROWEST, widestX);
        int endDepth = Math.clamp((int) Math.round(walls.depth() * 0.27), NARROWEST, widestZ);
        int north = walls.minZ() + endDepth - 1;
        int south = walls.maxZ() - endDepth + 1;
        int frontStoreys = floors(storeys, wingStoreys, rng);
        return new BuildingOutline(BuildingFootprint.COURTYARD, List.of(
                BuildingWing.main(walls.minX(), walls.minZ(), walls.maxX(), north, storeys, true),
                BuildingWing.main(walls.minX(), south, walls.maxX(), walls.maxZ(), frontStoreys, true),
                BuildingWing.side(walls.minX(), north, walls.minX() + sideWidth - 1, south, frontStoreys, true, true),
                BuildingWing.side(walls.maxX() - sideWidth + 1, north, walls.maxX(), south, frontStoreys, true, true)), 1,
                new BuildBox(walls.minX() + sideWidth, 0, north + 1, walls.maxX() - sideWidth, 0, south - 1), List.of());
    }

    private static int share(int blocks, int leave, double least, double most, RNG rng) {
        return Math.clamp((int) Math.round(blocks * rng.d(least, most)), NARROWEST, blocks - leave);
    }

    private static boolean isTower(int storeys, Integer wingStoreys) {
        return wingStoreys != null && wingStoreys > storeys;
    }

    /** How deep the main wing is; it leaves a taller wing a square to stand on. */
    private static int mainDepth(int depth, int wingWidth, int storeys, Integer wingStoreys, RNG rng) {
        return isTower(storeys, wingStoreys) ? Math.clamp(depth - wingWidth + 1, NARROWEST, depth - SMALLEST_NOTCH)
                : share(depth, SMALLEST_NOTCH, 0.5, 0.65, rng);
    }

    private static int floors(int storeys, Integer wingStoreys, RNG rng) {
        if (wingStoreys != null) {
            return wingStoreys;
        }
        return storeys > 1 && rng.nextDouble() < LOWER_WING_CHANCE ? storeys - 1 : storeys;
    }

    /** The same outline without the floors above {@code storeys}. */
    BuildingOutline upTo(int storeys) {
        return new BuildingOutline(footprint, wings.stream().map(wing -> wing.upTo(storeys)).toList(), doorWing, court,
                joints.stream().map(joint -> new Joint(joint.x(), joint.z(), joint.out(), Math.min(storeys, joint.storeys()))).toList());
    }

    /** The same outline without turrets and lean-tos. */
    BuildingOutline withoutAdditions() {
        return new BuildingOutline(footprint, wings.stream().filter(wing -> !wing.isAddition()).toList(), doorWing, court, List.of());
    }

    BuildingWing main() {
        return wings.getFirst();
    }

    /** Whether the column is in the main wing's own wall with a turret or lean-to on the other side. */
    boolean isBuiltAgainst(int x, int z) {
        return !joints.isEmpty() && main().isEdge(x, z) && wings.stream().anyMatch(wing -> wing.isAddition() && wing.contains(x, z));
    }

    int storeys() {
        return wings.stream().mapToInt(BuildingWing::storeys).max().orElse(1);
    }

    boolean facesCourt(int x, int z) {
        return court != null && court.contains(x, 0, z);
    }
}
