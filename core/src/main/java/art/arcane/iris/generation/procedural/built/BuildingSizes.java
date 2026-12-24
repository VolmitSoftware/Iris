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
 * The measures of one building with every range rolled and fitted to its plot.
 *
 * @param plot       everything the building may fill, eaves, steps and porch included
 * @param walls      the outside of the ground floor's walls
 * @param raise      blocks the ground floor's surface is above the ground
 * @param jetty      blocks the upper floors reach out over the front
 * @param taper      blocks each side steps in from one floor to the next
 * @param crown      blocks the top floor reaches out on every side
 * @param roomFloor  floor blocks a room should have
 * @param porch      what fits in front of the door
 * @param balcony    whether the floor above the front door has a balcony
 * @param dormers    whether windows are built out of the roof
 */
record BuildingSizes(BuildBox plot, BuildBox walls, int storeys, int storeyHeight, boolean basement, int raise, int jetty, double taper, int crown,
                     boolean turret, boolean leanTo, int bay, int windowWidth, int windowHeight, boolean shutters, int roomFloor, BuildingPorch porch,
                     boolean balcony, boolean dormers) {
    /** The narrowest floor a tower narrows to. */
    private static final int NARROWEST_TOP = 7;

    BuildingSizes withoutBasement() {
        return new BuildingSizes(plot, walls, storeys, storeyHeight, false, raise, jetty, taper, crown, turret, leanTo, bay, windowWidth, windowHeight,
                shutters, roomFloor, porch, balcony, dormers);
    }

    /** Blocks the walls of a floor stand in from those of the ground floor; negative where they reach out. */
    int setback(BuildingWing main, int level) {
        boolean top = crown > 0 && level > 0 && level == main.storeys() - 1;
        int most = Math.max(0, (Math.min(main.width(), main.depth()) - NARROWEST_TOP) / 2);
        return Math.min(most, (int) Math.floor(taper * (top ? level - 1 : Math.max(0, level)) + 1e-6)) - (top ? crown : 0);
    }
}
