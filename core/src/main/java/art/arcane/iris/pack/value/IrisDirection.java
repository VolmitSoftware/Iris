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

package art.arcane.iris.pack.value;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.data.Cuboid.CuboidDirection;
import org.bukkit.Axis;
import org.bukkit.block.BlockFace;


/**
 * Directions
 *
 * @author cyberpwn
 */
@Description("A direction object")
public enum IrisDirection {
    @Description("0, 1, 0")
    UP_POSITIVE_Y(0, 1, 0, CuboidDirection.Up),
    @Description("0, -1, 0")
    DOWN_NEGATIVE_Y(0, -1, 0, CuboidDirection.Down),
    @Description("0, 0, -1")
    NORTH_NEGATIVE_Z(0, 0, -1, CuboidDirection.North),
    @Description("0, 0, 1")
    SOUTH_POSITIVE_Z(0, 0, 1, CuboidDirection.South),
    @Description("1, 0, 0")
    EAST_POSITIVE_X(1, 0, 0, CuboidDirection.East),
    @Description("-1, 0, 0")
    WEST_NEGATIVE_X(-1, 0, 0, CuboidDirection.West);

    private final int x;
    private final int y;
    private final int z;
    private final CuboidDirection f;

    IrisDirection(int x, int y, int z, CuboidDirection f) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.f = f;
    }

    @Override
    public String toString() {
        return switch (this) {
            case DOWN_NEGATIVE_Y -> "Down";
            case EAST_POSITIVE_X -> "East";
            case NORTH_NEGATIVE_Z -> "North";
            case SOUTH_POSITIVE_Z -> "South";
            case UP_POSITIVE_Y -> "Up";
            case WEST_NEGATIVE_X -> "West";
        };

    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public CuboidDirection f() {
        return f;
    }

    /**
     * Get the byte value represented in some directional blocks
     *
     * @return the byte value
     */
    public byte byteValue() {
        switch (this) {
            case DOWN_NEGATIVE_Y:
                return 0;
            case EAST_POSITIVE_X:
                return 5;
            case NORTH_NEGATIVE_Z:
                return 2;
            case SOUTH_POSITIVE_Z:
                return 3;
            case UP_POSITIVE_Y:
                return 1;
            case WEST_NEGATIVE_X:
                return 4;
            default:
                break;
        }

        return -1;
    }

    public BlockFace getFace() {
        return switch (this) {
            case DOWN_NEGATIVE_Y -> BlockFace.DOWN;
            case EAST_POSITIVE_X -> BlockFace.EAST;
            case NORTH_NEGATIVE_Z -> BlockFace.NORTH;
            case SOUTH_POSITIVE_Z -> BlockFace.SOUTH;
            case UP_POSITIVE_Y -> BlockFace.UP;
            case WEST_NEGATIVE_X -> BlockFace.WEST;
        };

    }

    public Axis getAxis() {
        return switch (this) {
            case DOWN_NEGATIVE_Y, UP_POSITIVE_Y -> Axis.Y;
            case EAST_POSITIVE_X, WEST_NEGATIVE_X -> Axis.X;
            case NORTH_NEGATIVE_Z, SOUTH_POSITIVE_Z -> Axis.Z;
        };

    }
}
