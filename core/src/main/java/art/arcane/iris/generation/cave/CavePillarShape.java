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

package art.arcane.iris.generation.cave;

import art.arcane.volmlib.util.documentation.Description;

/** The silhouettes a pack may give the pillars of a cavern. */
@Description("The silhouette of a pillar.")
public enum CavePillarShape {
    @Description("A round column that widens into the floor by foot and into the ceiling by head.")
    COLUMN,
    @Description("A bundle of six-sided columns that step down away from the middle, like cooled basalt.")
    HEXAGONS,
    @Description("Wide on the floor and thin at the ceiling.")
    CONE,
    @Description("Pinched halfway up, wide at floor and ceiling.")
    HOURGLASS,
    @Description("A spike standing on the floor that stops short of the ceiling.")
    STALAGMITE,
    @Description("A spike hanging from the ceiling that stops short of the floor.")
    STALACTITE,
    @Description("A spike from the floor and one from the ceiling that almost meet.")
    JAWS,
    @Description("A banded stem under a wide capstone, free of the ceiling. head is the width of the capstone.")
    HOODOO,
    @Description("A column whose top opens into the ceiling like an umbrella. head is the width of the umbrella.")
    UMBRELLA,
    @Description("A hollow vent with openings at its foot and an open top.")
    CHIMNEY,
    @Description("Two to four strands wound around each other.")
    TWISTED,
    @Description("A trunk on spreading legs. A head above 1 also branches it into the ceiling.")
    ROOTED,
    @Description("A thin standing fin with a ragged top.")
    BLADE,
    @Description("A free arch with both ends on the floor.")
    ARCH,
    @Description("A snapped column: a stump, a stub above it and the fallen piece on the floor.")
    BROKEN,
    @Description("Bells stacked on each other, each widest at its rim.")
    TIERED,
    @Description("A string of round beads.")
    BEADED,
    @Description("A group of thin columns and spikes of different heights.")
    CLUSTER,
    @Description("A thin core with a ramp winding up around it.")
    SPIRAL,
    @Description("A wavy sheet hanging from the ceiling.")
    CURTAIN,
    @Description("Pointed crystals leaning out of one spot on the floor, some with a twin on the ceiling.")
    SHARDS
}
