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
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.data.Cuboid.CuboidDirection;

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

    public static KList<IrisDirection> news() {
        return new KList<IrisDirection>().add(NORTH_NEGATIVE_Z, EAST_POSITIVE_X, WEST_NEGATIVE_X, SOUTH_POSITIVE_Z);
    }

    public static KList<IrisDirection> udnews() {
        return new KList<IrisDirection>().add(UP_POSITIVE_Y, DOWN_NEGATIVE_Y, NORTH_NEGATIVE_Z, EAST_POSITIVE_X, WEST_NEGATIVE_X, SOUTH_POSITIVE_Z);
    }

    /**
     * Get the directional value from the given byte from common directional blocks
     * (MUST BE BETWEEN 0 and 5 INCLUSIVE)
     *
     * @param b the byte
     * @return the direction or null if the byte is outside of the inclusive range
     * 0-5
     */
    public static IrisDirection fromByte(byte b) {
        if (b > 5 || b < 0) {
            return null;
        }

        if (b == 0) {
            return DOWN_NEGATIVE_Y;
        } else if (b == 1) {
            return UP_POSITIVE_Y;
        } else if (b == 2) {
            return NORTH_NEGATIVE_Z;
        } else if (b == 3) {
            return SOUTH_POSITIVE_Z;
        } else if (b == 4) {
            return WEST_NEGATIVE_X;
        } else {
            return EAST_POSITIVE_X;
        }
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

    public boolean isVertical() {
        return equals(DOWN_NEGATIVE_Y) || equals(UP_POSITIVE_Y);
    }

    public boolean isCrooked(IrisDirection to) {
        if (equals(to.reverse())) {
            return false;
        }

        return !equals(to);
    }

    public IrisDirection reverse() {
        switch (this) {
            case DOWN_NEGATIVE_Y:
                return UP_POSITIVE_Y;
            case EAST_POSITIVE_X:
                return WEST_NEGATIVE_X;
            case NORTH_NEGATIVE_Z:
                return SOUTH_POSITIVE_Z;
            case SOUTH_POSITIVE_Z:
                return NORTH_NEGATIVE_Z;
            case UP_POSITIVE_Y:
                return DOWN_NEGATIVE_Y;
            case WEST_NEGATIVE_X:
                return EAST_POSITIVE_X;
            default:
                break;
        }

        return EAST_POSITIVE_X;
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
}
