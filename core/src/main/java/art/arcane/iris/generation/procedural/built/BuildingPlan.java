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

import art.arcane.iris.generation.procedural.BlockFace;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Where everything of one building goes, before a block is placed.
 *
 * @param basement null when there is none
 * @param storeys  the floors above the ground, from the bottom up
 * @param flights  the stairs, the ones out of the basement first when there is one
 * @param door     the front door in the outside of the wall
 * @param hearth   where the fireplace is in the ground floor's outside wall; null for none
 * @param layers   the outlines of walls that move as they rise; null when the walls stand straight
 * @param oriels   the bay windows
 * @param attic    the floor under the roof; null when there is none
 */
record BuildingPlan(BuildingSizes sizes, BuildingOutline outline, StoreyPlan basement, List<StoreyPlan> storeys,
                    List<StairFlight> flights, WallOpening door, Hearth hearth, WallLayers layers, List<Oriel> oriels, StoreyPlan attic) {
    /** A column of the plot. */
    record Column(int x, int z) {
        Column beside(BlockFace side, int blocks) {
            return new Column(x + side.stepX() * blocks, z + side.stepZ() * blocks);
        }
    }

    /**
     * @param position the block along the run the fire burns in
     * @param stack    the column the chimney stands in, for each layer from the ground floor's own up; a single one when it runs straight up
     * @param chimney  what stands there when the recipe names its own kinds of chimneys; null for a plain one
     */
    record Hearth(WallRun run, int position, List<Column> stack, ChimneyStack chimney) {
        Column at(int layer) {
            return stack.get(Math.clamp(layer, 0, stack.size() - 1));
        }

        /** Every column the chimney stands in at a layer; for a plain one without the foot beside its fireplace. */
        List<Column> columns(int layer) {
            return chimney == null ? List.of(at(layer)) : chimney.columns(at(layer), run, layer);
        }

        /** Blocks it reaches to each side of its middle column where it leaves the roof. */
        int aside() {
            return chimney == null ? 0 : chimney.width() / 2 + Math.abs(chimney.firstBend());
        }

        /** The column the chimney leaves the roof in. */
        Column top() {
            return stack.getLast();
        }
    }

    BuildingPlan withOriels(List<Oriel> found) {
        return new BuildingPlan(sizes, outline, basement, storeys, flights, door, hearth, layers, found, attic);
    }

    boolean isInOriel(int x, int y, int z) {
        return !oriels.isEmpty() && oriels.stream().anyMatch(oriel -> oriel.contains(x, y, z));
    }

    /** Whether a balcony runs around a floor. Without a door to it there is none. */
    boolean hasGallery(int level) {
        return sizes.galleries().contains(level) && level < storeys.size()
                && storeys.get(level).openings().stream().anyMatch(opening -> opening.kind() == WallOpening.Kind.SIDE_DOOR);
    }

    /** Whether eaves have to leave the spot open for a bay window. */
    boolean isBeforeOriel(int x, int y, int z) {
        return !oriels.isEmpty() && oriels.stream().anyMatch(oriel -> oriel.cutsEaves(x, y, z));
    }

    StoreyPlan ground() {
        return storeys.getFirst();
    }

    /** The most blocks of one floor nobody can walk to. */
    int outOfReach() {
        int most = basement == null ? 0 : basement.outOfReach();
        for (StoreyPlan storey : storeys) {
            most = Math.max(most, storey.outOfReach());
        }
        return attic == null ? most : Math.max(most, attic.outOfReach());
    }

    /**
     * The wings as they stand on a floor, without the ones that end lower. Where walls move within the floor, what every
     * layer of it has in common, so that its rooms stand straight.
     */
    static List<BuildingWing> wingsAt(BuildingOutline outline, int level, BuildingSizes sizes) {
        return outline.wings().stream().filter(wing -> wing.storeys() > level).map(wing -> {
            BuildingWing standing = standing(outline, wing, level, sizes);
            if (sizes.curve().isStraight()) {
                return standing;
            }
            int first = Math.max(0, level) * sizes.storeyHeight();
            return BuildingWing.shared(IntStream.range(1, sizes.storeyHeight()).mapToObj(row -> sizes.curve().at(first + row).of(standing)).toList());
        }).toList();
    }

    private static BuildingWing standing(BuildingOutline outline, BuildingWing wing, int level, BuildingSizes sizes) {
        if (level <= 0 || wing.isAddition()) {
            return wing;
        }
        BuildingWing narrowed = outline.footprint().onePiece() ? wing.grown(-sizes.setback(wing, level)) : wing;
        return sizes.jetty() == 0 ? narrowed : narrowed.forward(sizes.jetty());
    }

    /** The wings in one layer of blocks, the ground floor's own being layer 0. */
    static List<BuildingWing> wingsIn(BuildingOutline outline, BuildingSizes sizes, int layer) {
        int level = Math.max(0, layer - 1) / sizes.storeyHeight();
        return outline.wings().stream().filter(wing -> wing.storeys() > level).map(wing -> sizes.curve().at(layer).of(standing(outline, wing, level, sizes))).toList();
    }

    List<BuildingWing> wingsAt(int level) {
        return wingsAt(outline, level, sizes);
    }

    /** The wings right under the ceiling of a floor, where their roofs begin. */
    List<BuildingWing> wingsUnderRoof(int level) {
        return wingsUnderRoof(outline, sizes, level);
    }

    static List<BuildingWing> wingsUnderRoof(BuildingOutline outline, BuildingSizes sizes, int level) {
        return sizes.curve().isStraight() ? wingsAt(outline, level, sizes) : wingsIn(outline, sizes, (level + 1) * sizes.storeyHeight());
    }

    /** The outline right under the ceiling of a floor. */
    FloorGrid shellUnderRoof(StoreyPlan storey) {
        return layers == null ? storey.shell() : layers.at(storey.ceilingY());
    }

    /** The opening in the outside of the wall. */
    WallOpening outside(WallOpening opening) {
        return layers == null ? opening : layers.outside(opening);
    }
}
