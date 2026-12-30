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

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The roles built parts paint with. A role the recipe has no material for takes the next one it names, so walls, a roof and
 * a floor are enough for a whole building.
 */
public enum BuildRole {
    WALL(null, null),
    /** Outside walls above the ground floor. */
    UPPER(WALL, null),
    /** Walls under the ends of a roof. */
    GABLE(UPPER, null),
    /** Walls between rooms. */
    INNER(WALL, null),
    FOUNDATION(WALL, null),
    /** Sills, lintels, bands and roof edges. */
    TRIM(WALL, null),
    /** Posts and beams. */
    FRAME(TRIM, null),
    FLOOR(FRAME, null),
    ROOF(TRIM, null),
    /** The spots on the cap of a toadstool. */
    SPOT(TRIM, null),
    /** What is under the brim of a toadstool. */
    GILL(FLOOR, null),
    STEPS(FOUNDATION, null),
    CHIMNEY(FOUNDATION, null),
    DOOR(FLOOR, null),
    SHUTTER(DOOR, null),
    /** Tables, chairs and stairs inside. */
    FURNITURE(FLOOR, null),
    FENCE(FRAME, null),
    /** Posts on the tips of a roof and the railing along its ridge. */
    FINIAL(FENCE, null),
    WINDOW(null, "minecraft:glass_pane"),
    LIGHT(null, "minecraft:lantern"),
    /** What grows in window boxes. */
    PLANTS(null, "minecraft:potted_red_tulip");

    private static final Map<String, BuildRole> BY_NAME = new HashMap<>();

    static {
        for (BuildRole role : values()) {
            BY_NAME.put(role.key(), role);
        }
    }

    private final BuildRole next;
    private final String block;

    BuildRole(BuildRole next, String block) {
        this.next = next;
        this.block = block;
    }

    /** The role with the name; null when built parts have no such role. */
    public static BuildRole of(String name) {
        return BY_NAME.get(name);
    }

    /** As a material writes it, like {@code upper}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Keep circulation and its supports when the mask reserves access. */
    public boolean protectsAccess() {
        return this == FOUNDATION || this == FLOOR || this == STEPS || this == DOOR || this == FURNITURE;
    }

    /** The role that stands in for this one; null when none does. */
    public BuildRole next() {
        return next;
    }

    /** The block that stands in for this role; null when none does. */
    public String block() {
        return block;
    }
}
