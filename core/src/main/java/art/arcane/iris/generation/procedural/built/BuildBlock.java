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

import art.arcane.iris.structure.object.ObjectFixture;

/**
 * One block a built part places.
 *
 * @param role    the material role it is painted with; null takes the part's own role
 * @param block   a block state placed as it is instead of the role's material; null uses the material
 * @param shape   how it is cut and turned
 * @param fixture what it holds; null for a plain block
 * @param instead the role that paints it where the role's own block has no such cut; null leaves the block whole
 */
public record BuildBlock(String role, String block, BlockShape shape, ObjectFixture fixture, String instead) {
    public static BuildBlock of(String role) {
        return new BuildBlock(role, null, BlockShape.FULL, null, null);
    }

    public static BuildBlock of(String role, BlockShape shape) {
        return new BuildBlock(role, null, shape, null, null);
    }

    /** A cut that is left out where neither the role's block nor that of {@code instead} has it. */
    public static BuildBlock cut(String role, String instead, BlockShape shape) {
        return new BuildBlock(role, null, shape, null, instead);
    }

    public static BuildBlock exact(String role, String block, BlockShape shape) {
        return new BuildBlock(role, block, shape, null, null);
    }

    public BuildBlock holding(ObjectFixture held) {
        return new BuildBlock(role, block, shape, held, instead);
    }

    public BuildBlock turned(int quarters) {
        BlockShape turned = shape.turned(quarters);
        return turned == shape ? this : new BuildBlock(role, block, turned, fixture, instead);
    }

    public BuildBlock mirrored() {
        return new BuildBlock(role, block, shape.mirrored(), fixture, instead);
    }
}
