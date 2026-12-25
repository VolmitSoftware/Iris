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

/** Why a hand-built piece does not go on at a door. */
enum JoinRefusal {
    NO_MATCHING_DOOR("No door of this kind and size"),
    MAX_REACHED("Its maximum is reached"),
    ZONE("Outside its zone"),
    LAST_DOOR("Has no other door to go on from"),
    OVERLAP("Overlaps another piece"),
    OUT_OF_REACH("Out of reach"),
    NO_COVER("Too little rock above"),
    TOO_DEEP("Too close to lava or bedrock"),
    CAVE("Opens into a cave"),
    FEW_CORNERS("Too few of its lowest corners lie in a cave"),
    MANY_CORNERS("Too many of its lowest corners lie in a cave"),
    UNEVEN("The land lies at another height"),
    WATER("Stands in water"),
    WRONG_BIOME("Outside the biome"),
    HOLLOW("The ground under it is hollow");

    private final String text;

    JoinRefusal(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }

    /** The same said of a whole site that cannot stand where its first piece does not. */
    LayoutRefusal ofSite() {
        return switch (this) {
            case UNEVEN -> LayoutRefusal.TOO_STEEP;
            case WATER -> LayoutRefusal.WATER;
            case WRONG_BIOME -> LayoutRefusal.WRONG_BIOME;
            case HOLLOW -> LayoutRefusal.HOLLOW_GROUND;
            case FEW_CORNERS, MANY_CORNERS -> LayoutRefusal.NOT_AT_A_CAVE;
            default -> LayoutRefusal.NO_ROOM;
        };
    }
}
