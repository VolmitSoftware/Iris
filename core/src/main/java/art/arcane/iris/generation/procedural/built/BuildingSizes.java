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

import java.util.List;

/**
 * The measures of one building with every range rolled and fitted to its plot.
 *
 * @param plot       everything the building may fill, eaves, steps and porch included
 * @param walls      the outside of the ground floor's walls
 * @param raise      blocks the ground floor's surface is above the ground
 * @param jetty      blocks the upper floors reach out over the front
 * @param taper      blocks each side steps in from one floor to the next
 * @param crown      blocks the top floor reaches out on every side
 * @param curve      how the walls move as they rise
 * @param skirt      blocks the roofs between the floors reach out from the walls
 * @param foot       blocks the walls spread out at the ground
 * @param oriels     whether bay windows stand out of its walls
 * @param galleries  the floors around which a round balcony runs
 * @param chimney    the kind of chimney; null for a plain one
 * @param eaves      how far roofs can reach past the walls without leaving the plot
 * @param window     the size of the windows
 * @param mixed      the kinds of window each bay draws from; empty where all of them are alike
 * @param slanted    the chance of a window in each slanted part of a round wall
 * @param glass      rows of a floor its windows may take
 * @param roomFloor  floor blocks a room should have
 * @param porch      what fits in front of the door
 * @param balcony    whether the floor above the front door has a balcony
 * @param dormers    whether windows are built out of the roof
 * @param attic      whether the space under the roof is a floor where it is high enough
 */
record BuildingSizes(BuildBox plot, BuildBox walls, int storeys, int storeyHeight, boolean basement, int raise, int jetty, double taper, int crown,
                     WallCurve curve, int skirt, int foot, boolean oriels, List<Integer> galleries, ChimneyLook chimney, int eaves, boolean turret, boolean leanTo, int bay, WindowLook window, List<BuildingWindows> mixed, double slanted, int glass, int roomFloor, BuildingPorch porch,
                     boolean balcony, boolean dormers, boolean attic) {
    /** The narrowest floor a tower narrows to. */
    private static final int NARROWEST_TOP = 7;

    BuildingSizes withoutBasement() {
        return new BuildingSizes(plot, walls, storeys, storeyHeight, false, raise, jetty, taper, crown, curve, skirt, foot, oriels, galleries, chimney, eaves, turret, leanTo, bay,
                window, mixed, slanted, glass, roomFloor, porch, balcony, dormers, attic);
    }

    BuildingSizes withoutAttic() {
        return new BuildingSizes(plot, walls, storeys, storeyHeight, basement, raise, jetty, taper, crown, curve, skirt, foot, oriels, galleries, chimney, eaves, turret, leanTo, bay,
                window, mixed, slanted, glass, roomFloor, porch, balcony, dormers, false);
    }

    /** Blocks the walls of a floor stand in from those of the ground floor; negative where they reach out. */
    int setback(BuildingWing main, int level) {
        boolean top = crown > 0 && level > 0 && level == main.storeys() - 1;
        int most = Math.max(0, (Math.min(main.width(), main.depth()) - NARROWEST_TOP) / 2);
        return Math.min(most, (int) Math.floor(taper * (top ? level - 1 : Math.max(0, level)) + 1e-6)) - (top ? crown : 0);
    }
}
