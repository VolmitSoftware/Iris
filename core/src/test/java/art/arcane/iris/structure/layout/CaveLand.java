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

/**
 * Land with one cave room of a pack in it.
 *
 * @param kept whether the cave overwrites what is built in it
 */
record CaveLand(LayoutTerrain land, LayoutBox cave, boolean kept) implements LayoutTerrain {
    /** A cave without an end to the east of a column. */
    static CaveLand eastOf(int x) {
        return new CaveLand(SampleLand.flat(), new LayoutBox(new LayoutBounds(x, -500, 500, 500), -60, 60), false);
    }

    @Override
    public int ground(int x, int z) {
        return land.ground(x, z);
    }

    @Override
    public int waterSurface(int x, int z) {
        return land.waterSurface(x, z);
    }

    @Override
    public int minY() {
        return land.minY();
    }

    @Override
    public int maxY() {
        return land.maxY();
    }

    @Override
    public boolean showsCaves() {
        return true;
    }

    @Override
    public boolean isCave(int x, int y, int z) {
        return cave.columns().contains(x, z) && y >= cave.minY() && y <= cave.maxY();
    }

    @Override
    public boolean isTaken(LayoutBounds columns, int minY, int maxY) {
        return cave.intersects(new LayoutBox(columns, minY, maxY), 0);
    }

    @Override
    public boolean isKept(LayoutBox box) {
        return kept && cave.intersects(box, 0);
    }
}
