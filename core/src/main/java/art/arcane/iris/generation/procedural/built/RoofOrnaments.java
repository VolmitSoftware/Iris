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
 * What stands on a roof, hangs from it and is painted on it.
 *
 * @param finial   how tall the posts on its tips are; {@link #UNSET} leaves that to the shape
 * @param crest    whether a railing runs along the ridge or around a flat top
 * @param lanterns whether a light hangs under every corner of the eaves
 * @param ribs     how many stripes run up a round roof
 * @param twist    how many turns the stripes make on their way up
 * @param turrets  how many small turrets stand on the brim
 * @param turned   the quarter of the brim the first of them stands in
 */
record RoofOrnaments(int finial, boolean crest, boolean lanterns, int ribs, double twist, int turrets, int turned) {
    static final int UNSET = -1;
    static final RoofOrnaments NONE = new RoofOrnaments(UNSET, false, false, 0, 0, 0, 0);
}
