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

/**
 * One block of a building's outline, walls included, with how many floors stand on it and which way its ridge runs.
 *
 * @param against    for something built against the main wing, the side of it the main wing is on; null for wings
 * @param joinsNorth whether its north wall is another wing's
 */
record BuildingWing(int minX, int minZ, int maxX, int maxZ, int storeys, boolean ridgeEastWest, PlanShape shape, Kind kind, BlockFace against,
                    boolean joinsNorth, boolean joinsSouth) {
    enum Kind {
        WING,
        TURRET,
        LEAN_TO
    }

    static BuildingWing main(int minX, int minZ, int maxX, int maxZ, int storeys, boolean ridgeEastWest) {
        return main(new BuildBox(minX, 0, minZ, maxX, 0, maxZ), storeys, ridgeEastWest, PlanShape.SQUARE);
    }

    static BuildingWing main(BuildBox walls, int storeys, boolean ridgeEastWest, PlanShape shape) {
        return new BuildingWing(walls.minX(), walls.minZ(), walls.maxX(), walls.maxZ(), storeys, ridgeEastWest, shape, Kind.WING, null, false, false);
    }

    static BuildingWing side(int minX, int minZ, int maxX, int maxZ, int storeys, boolean joinsNorth, boolean joinsSouth) {
        return new BuildingWing(minX, minZ, maxX, maxZ, storeys, false, PlanShape.SQUARE, Kind.WING, null, joinsNorth, joinsSouth);
    }

    static BuildingWing addition(BuildBox walls, int storeys, PlanShape shape, Kind kind, BlockFace against) {
        return new BuildingWing(walls.minX(), walls.minZ(), walls.maxX(), walls.maxZ(), storeys, against == BlockFace.SOUTH, shape, kind, against, false, false);
    }

    int width() {
        return maxX - minX + 1;
    }

    int depth() {
        return maxZ - minZ + 1;
    }

    boolean isSquare() {
        return shape == PlanShape.SQUARE;
    }

    boolean isAddition() {
        return kind != Kind.WING;
    }

    BuildingWing upTo(int most) {
        return new BuildingWing(minX, minZ, maxX, maxZ, Math.min(most, storeys), ridgeEastWest, shape, kind, against, joinsNorth, joinsSouth);
    }

    /** The wing with its walls moved out by so many blocks on every side, or in when negative. */
    BuildingWing grown(int blocks) {
        return new BuildingWing(minX - blocks, minZ - blocks, maxX + blocks, maxZ + blocks, storeys, ridgeEastWest, shape, kind, against, joinsNorth, joinsSouth);
    }

    /** The wing with its front moved out, and its seam with the wing behind it. */
    BuildingWing forward(int blocks) {
        return new BuildingWing(minX, minZ + (joinsNorth ? blocks : 0), maxX, maxZ + blocks, storeys, ridgeEastWest, shape, kind, against, joinsNorth, joinsSouth);
    }

    /** The part of the wing that another of the same shape covers too. */
    BuildingWing within(BuildingWing other) {
        return new BuildingWing(Math.max(minX, other.minX), Math.max(minZ, other.minZ), Math.min(maxX, other.maxX), Math.min(maxZ, other.maxZ),
                storeys, ridgeEastWest, shape, kind, against, joinsNorth, joinsSouth);
    }

    boolean contains(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ
                && (isSquare() || shape.inward(x - (minX + maxX) / 2D, z - (minZ + maxZ) / 2D, width() / 2D) >= 0);
    }

    /** Whether the column is in the wing's own outer walls, also where something is built against them. */
    boolean isEdge(int x, int z) {
        return contains(x, z) && !(contains(x - 1, z) && contains(x + 1, z) && contains(x, z - 1) && contains(x, z + 1));
    }
}
