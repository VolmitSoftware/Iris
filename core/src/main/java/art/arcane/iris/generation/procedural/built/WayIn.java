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

/**
 * The air before the front door that nothing may fill, so that people walk straight up to it over its steps and porch.
 *
 * @param deck  how far the porch floor reaches out from the wall
 * @param raise how many steps lead down from there
 */
record WayIn(WallOpening door, int deck, int raise) {
    private static final int PERSON = 2;

    static WayIn to(WallOpening door, BuildingSizes sizes) {
        return new WayIn(door, sizes.porch() == BuildingPorch.PORCH ? FacadeDrawing.PLATFORM_DEPTH : 0, sizes.raise());
    }

    /** The first row of open ground, past the porch and the steps. */
    int groundZ() {
        return wallZ() + deck + raise + 1;
    }

    /** Whether the column lies before the door or up to {@code beside} blocks to the side of it, however far out. */
    boolean isBefore(int x, int z, int beside) {
        return z > wallZ() && x >= door.run().x(door.start()) - beside && x <= door.run().x(door.end()) + beside;
    }

    /** How far to each side of the door its lights and hood, its porch or its open leaves reach. */
    int dressed() {
        return deck > 0 || door.width() > 2 ? 2 : 1;
    }

    boolean needs(int x, int y, int z) {
        if (!isBefore(x, z, 0)) {
            return false;
        }
        int lowestY = Math.max(0, door.bottom() - Math.max(0, z - wallZ() - deck));
        return y >= lowestY && y < lowestY + (raise > 0 ? StairFlight.HEADROOM : PERSON);
    }

    private int wallZ() {
        return door.run().z(0);
    }
}
