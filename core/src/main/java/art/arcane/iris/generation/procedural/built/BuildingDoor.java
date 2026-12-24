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

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

@Description("The front door of a building. It uses the door role.")
public final class BuildingDoor {
    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_DOOR_WIDTH)
    @Description("Blocks from side to side. 2 is a double door, 3 a barn door that stands open.")
    private int width = 1;

    @Description("If true the doorway stands open, without a door in it.")
    private boolean open = false;

    @Description("The outline of the doorway. ARCHED rounds off double doors. ROUND and POINTED set the door into a wider ring of stairs and fill the rest with the door role; where the wall is too short for that the doorway is SQUARE.")
    private OpeningShape shape = OpeningShape.SQUARE;

    @Description("If true a ring of the foundation role stands out from the wall around the doorway.")
    private boolean surround = false;

    @Description("What shelters it.")
    private BuildingPorch porch = BuildingPorch.NONE;

    @Description("If true a light hangs beside it.")
    private boolean light = true;

    int width() {
        return Math.clamp(width, 1, PackLimits.MAX_DOOR_WIDTH);
    }

    boolean open() {
        return open || width() > 2;
    }

    OpeningShape shape() {
        return shape == null ? OpeningShape.SQUARE : shape;
    }

    /** Whether a single or double door hangs in a wider ring of its shape. */
    boolean isRinged() {
        return width() <= 2 && (shape() == OpeningShape.ROUND || shape() == OpeningShape.POINTED);
    }

    boolean surround() {
        return surround;
    }

    BuildingPorch porch() {
        return porch == null ? BuildingPorch.NONE : porch;
    }

    boolean light() {
        return light;
    }
}
