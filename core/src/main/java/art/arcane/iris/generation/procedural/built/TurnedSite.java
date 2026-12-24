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

import java.util.List;

/** Draws on another site turned clockwise by quarter turns seen from above, then moved. */
record TurnedSite(BuildSite site, int quarters, int moveX, int moveY, int moveZ) implements BuildSite {
    @Override
    public boolean has(int x, int y, int z) {
        return site.has(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public boolean isUncut(int x, int y, int z) {
        return site.isUncut(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public boolean put(int x, int y, int z, BuildBlock block) {
        return site.put(outerX(x, z), y + moveY, outerZ(x, z), block.turned(quarters));
    }

    @Override
    public void remove(int x, int y, int z) {
        site.remove(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public void clear(int x, int y, int z) {
        site.clear(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public void spare(int x, int y, int z) {
        site.spare(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public void indoors(int x, int y, int z) {
        site.indoors(outerX(x, z), y + moveY, outerZ(x, z));
    }

    @Override
    public void corners(List<int[]> tops) {
        site.corners(tops.stream().map(top -> new int[]{outerX(top[0], top[2]), top[1] + moveY, outerZ(top[0], top[2])}).toList());
    }

    @Override
    public void anchor(String name, int x, int y, int z, BlockFace facing) {
        site.anchor(name, outerX(x, z), y + moveY, outerZ(x, z), facing.turned(quarters));
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        return site.holds(condition);
    }

    @Override
    public BuildBox parent() {
        BuildBox outer = site.parent();
        if (outer == null) {
            return null;
        }
        int firstX = innerX(outer.minX(), outer.minZ());
        int firstZ = innerZ(outer.minX(), outer.minZ());
        int lastX = innerX(outer.maxX(), outer.maxZ());
        int lastZ = innerZ(outer.maxX(), outer.maxZ());
        return new BuildBox(Math.min(firstX, lastX), outer.minY() - moveY, Math.min(firstZ, lastZ),
                Math.max(firstX, lastX), outer.maxY() - moveY, Math.max(firstZ, lastZ));
    }

    @Override
    public BuildBox standing(int width, int height, int depth) {
        boolean across = quarters % 2 != 0;
        return site.standing(across ? depth : width, height, across ? width : depth).turned(4 - quarters);
    }

    private int outerX(int x, int z) {
        return moveX + switch (quarters) {
            case 1 -> -z;
            case 2 -> -x;
            case 3 -> z;
            default -> x;
        };
    }

    private int outerZ(int x, int z) {
        return moveZ + switch (quarters) {
            case 1 -> x;
            case 2 -> -z;
            case 3 -> -x;
            default -> z;
        };
    }

    private int innerX(int outerX, int outerZ) {
        int x = outerX - moveX;
        int z = outerZ - moveZ;
        return switch (quarters) {
            case 1 -> z;
            case 2 -> -x;
            case 3 -> -z;
            default -> x;
        };
    }

    private int innerZ(int outerX, int outerZ) {
        int x = outerX - moveX;
        int z = outerZ - moveZ;
        return switch (quarters) {
            case 1 -> -x;
            case 2 -> -z;
            case 3 -> x;
            default -> z;
        };
    }
}
