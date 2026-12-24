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
 * What one building drew from the looks its recipe offers.
 *
 * @param roof     the roof of the main wing
 * @param wingRoof the roof of turrets and of wings that end at another height than the main one
 */
record BuildingStyle(BuildingFrame frame, BuildingWindows windows, BuildingDoor door, RoofStyle roof, RoofStyle wingRoof, boolean openRoof,
                     boolean beamEnds, List<BuildingRoom> rooms) {
    private static final double LEAN_TO_PITCH = 0.5;

    BuildingStyle withEaves(int blocks) {
        return new BuildingStyle(frame, windows, door, roof.withOverhang(blocks), wingRoof.withOverhang(blocks), openRoof, beamEnds, rooms);
    }

    /** The roof a wing carries in the outline. */
    RoofStyle roofOf(BuildingWing wing, BuildingOutline outline) {
        if (wing.kind() == BuildingWing.Kind.LEAN_TO) {
            return new RoofStyle(RoofShape.SHED, RoofRidge.LONG, LEAN_TO_PITCH, Math.min(1, roof.overhang()), 0, 0, false);
        }
        RoofStyle style = !wing.isAddition() && wing.storeys() == outline.wings().getFirst().storeys() ? roof : wingRoof;
        boolean fits = wing.isSquare() || style.shape() == RoofShape.FLAT || style.shape() == RoofShape.DOME || style.shape() == RoofShape.MANSARD || style.shape().isRounded();
        return fits ? style : style.shaped(RoofShape.CONE);
    }
}
