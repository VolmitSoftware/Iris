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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.FittedPiece.Footing;

import java.util.List;

/** Where the pieces of an assembly may stand, among each other and in the land. */
final class AssemblyLand {
    /** How far a piece on the surface may dig into the land or stand over it, in blocks. */
    private static final int MOST_CUT = 5;

    private final AssemblySetting set;
    private final LayoutTerrain terrain;
    private final LayoutBounds underground;
    private final LayoutBounds yard;
    private final int lowest;

    AssemblyLand(AssemblySetting set) {
        this.set = set;
        this.terrain = set.context.terrain();
        this.underground = around(true);
        this.yard = around(false);
        this.lowest = Math.max(terrain.minY() + 3, terrain.lavaSurface() == LayoutTerrain.DRY ? Integer.MIN_VALUE : terrain.lavaSurface() + 2);
    }

    /** How many blocks of a site's reach stay free of its pieces: for the walls that close it to caves, and for the slopes around levelled ground. */
    static int margin(boolean buried) {
        return buried ? 1 : 1 + LayoutDraft.SOFTEN_REACH;
    }

    private LayoutBounds around(boolean buried) {
        int radius = Math.max(0, set.context.radius() - margin(buried));
        return new LayoutBounds(set.context.x(), set.context.z(), set.context.x(), set.context.z()).grown(radius);
    }

    /** The lowest layer anything may have. */
    int lowest() {
        return lowest;
    }

    /** The ground of the lowest column. */
    int lowestGround(LayoutBounds columns) {
        int ground = Integer.MAX_VALUE;
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                ground = Math.min(ground, terrain.ground(x, z));
            }
        }
        return ground;
    }

    /** What a piece that follows the ground lies on: the ground, or a deck over water. */
    int followed(int x, int z) {
        return terrain.isWater(x, z) ? terrain.waterSurface(x, z) + 1 : terrain.ground(x, z);
    }

    /**
     * Finds what the piece rests on and what keeps it from standing there; null when it may. Whatever takes long to find
     * out comes last.
     *
     * @param through which of its doors it is joined at
     * @param from    the piece it goes on from; null for the start
     * @param exit    the door of that piece
     */
    JoinRefusal refuses(FittedPiece piece, int through, FittedPiece from, PieceDoor exit, StandingPieces standing) {
        JoinRefusal refusal = null;
        for (Footing footing : footings(piece, from, exit)) {
            piece.rest(footing);
            piece.cover(footing == Footing.BURIED && from != null && from.isOnLand() && exit.side() == BlockFace.DOWN ? from : null);
            refusal = refuses(piece, from, standing);
            if (refusal == null) {
                refusal = switch (footing) {
                    case GROUND -> refusesOnSurface(piece, from, standing);
                    case FOLLOWS -> refusesFollowing(piece, from == null || from.isFollowing() ? null : exit, through);
                    case FREE -> refusesFree(piece, from, standing);
                    case BURIED -> refusesBuried(piece, from);
                };
            }
            if (refusal == null) {
                return null;
            }
        }
        return refusal;
    }

    /** What the piece may rest on, the likeliest first. */
    private List<Footing> footings(FittedPiece piece, FittedPiece from, PieceDoor exit) {
        if (piece.isFollowing()) {
            return List.of(Footing.FOLLOWS);
        }
        boolean isOnSurface = set.isOnSurface(piece.option().entry());
        boolean isLevelled = set.layout.isLevelLand();
        if (isOnSurface && !isLevelled || from != null && exit.side() == BlockFace.UP && from.footing() != Footing.BURIED) {
            return List.of(Footing.FREE);
        }
        if (from != null && from.footing() == Footing.FREE && isLevelled) {
            return isOnSurface ? List.of(Footing.FREE, Footing.GROUND) : List.of(Footing.FREE);
        }
        if (from != null && exit.side() == BlockFace.DOWN && from.isOnLand()) {
            return List.of(Footing.BURIED);
        }
        if (from != null && from.footing() == Footing.BURIED && !set.layout.isBuried()) {
            return List.of(Footing.BURIED, Footing.GROUND);
        }
        return List.of(isOnSurface ? Footing.GROUND : Footing.BURIED);
    }

    private JoinRefusal refuses(FittedPiece piece, FittedPiece from, StandingPieces standing) {
        if (!(piece.isOnLand() ? yard : underground).contains(piece.columns())) {
            return JoinRefusal.OUT_OF_REACH;
        }
        if (standing.any(piece.columns(), other -> other.columns().intersects(piece.columns(), 0) && other.box().intersects(piece.box(), 0)
                || other.doorstep() != null && other.doorstep().intersects(piece.box(), 0))) {
            return JoinRefusal.OVERLAP;
        }
        if (piece.box().minY() < lowest) {
            return JoinRefusal.TOO_DEEP;
        }
        LayoutBounds near = piece.columns().grown(LayoutDraft.SOFTEN_REACH);
        if (standing.any(near, other -> other.columns().intersects(near, 0) && (lacksCover(piece, other, from) || lacksCover(other, piece, from)))) {
            return JoinRefusal.NO_COVER;
        }
        return standing.any(near, other -> other.columns().intersects(near, 0) && (fillsUp(piece, other) || fillsUp(other, piece))) ? JoinRefusal.UNEVEN : null;
    }

    /** Whether too little ground would lie between a piece on the surface and one under the ground. */
    private boolean lacksCover(FittedPiece above, FittedPiece below, FittedPiece from) {
        if (!above.isOnLand() || below.footing() != Footing.BURIED || below.covered() != null && below.covered().contains(below.columns())
                || below == from && above.columns().contains(below.columns())) {
            return false;
        }
        return above.box().minY() + above.option().entry().getSink() - 1 - below.box().maxY() < set.cover;
    }

    /** Whether the land levelled for one piece would reach into one that rests on others. */
    private boolean fillsUp(FittedPiece levelled, FittedPiece free) {
        return levelled.footing() == Footing.GROUND && free.footing() == Footing.FREE && levelled.ground() >= free.box().minY();
    }

    private JoinRefusal refusesBuried(FittedPiece piece, FittedPiece from) {
        LayoutBox box = piece.box();
        LayoutBounds columns = box.columns();
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (terrain.ground(x, z) - box.maxY() < set.cover && (piece.covered() == null || !piece.covered().contains(x, z))) {
                    return JoinRefusal.NO_COVER;
                }
            }
        }
        if (set.layout.meetsCaves() ? terrain.isKept(box) : terrain.isNearCaveRoom(box)) {
            return JoinRefusal.CAVE;
        }
        return from == null ? set.refusesCorners(box) : null;
    }

    private JoinRefusal refusesFree(FittedPiece piece, FittedPiece from, StandingPieces standing) {
        LayoutBounds plot = piece.columns();
        if (!set.layout.isLevelLand()) {
            return from != null || set.context.fixedHeight() ? null : !terrain.suits(plot) ? JoinRefusal.WRONG_BIOME
                    : !set.context.entersWater() && isWet(plot, Integer.MIN_VALUE) ? JoinRefusal.WATER : null;
        }
        int bottom = piece.box().minY();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (terrain.ground(x, z) >= bottom && !isLevelled(new LayoutBounds(x, z, x, z), standing)) {
                    return JoinRefusal.UNEVEN;
                }
            }
        }
        return isWet(plot, bottom) ? JoinRefusal.WATER : null;
    }

    private boolean isWet(LayoutBounds plot, int from) {
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (terrain.isWater(x, z) && terrain.waterSurface(x, z) >= from) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether some of the columns are levelled for a piece that stands there. */
    private static boolean isLevelled(LayoutBounds columns, StandingPieces standing) {
        return standing.any(columns, other -> other.footing() == Footing.GROUND && other.columns().intersects(columns, 0));
    }

    private JoinRefusal refusesOnSurface(FittedPiece piece, FittedPiece from, StandingPieces standing) {
        LayoutBounds plot = piece.box().columns();
        int ground = piece.ground();
        if (from != null && !from.isOnLand() && !set.layout.isBuried() && isLevelled(plot, standing)) {
            return JoinRefusal.UNEVEN;
        }
        if (!terrain.suits(plot)) {
            return JoinRefusal.WRONG_BIOME;
        }
        boolean entersWater = set.context.entersWater();
        LayoutBounds around = plot.grown(1);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                int water = terrain.waterSurface(x, z);
                if (water > ground || !entersWater && water != LayoutTerrain.DRY && plot.contains(x, z)) {
                    return JoinRefusal.WATER;
                }
                int land = entersWater ? Math.max(water, terrain.ground(x, z)) : terrain.ground(x, z);
                if (plot.contains(x, z) && Math.abs(land - ground) > MOST_CUT) {
                    return JoinRefusal.UNEVEN;
                }
            }
        }
        if (piece.box().minY() < ground && terrain.isNearCaveRoom(new LayoutBox(plot, piece.box().minY(), Math.min(ground, piece.box().maxY())))) {
            return JoinRefusal.CAVE;
        }
        terrain.expectCavesUnder(List.of(plot));
        return terrain.isHollow(plot, ground) ? JoinRefusal.HOLLOW : null;
    }

    /** @param exit the door it goes on from; null unless that belongs to a piece that stays whole */
    private JoinRefusal refusesFollowing(FittedPiece piece, PieceDoor exit, int through) {
        LayoutBounds plot = piece.columns();
        if (exit != null && Math.abs(exit.y() - piece.doors().get(through).y()) > MOST_CUT) {
            return JoinRefusal.UNEVEN;
        }
        if (!terrain.suits(plot)) {
            return JoinRefusal.WRONG_BIOME;
        }
        if (!set.context.entersWater() && isWet(plot, Integer.MIN_VALUE)) {
            return JoinRefusal.WATER;
        }
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                int ground = followed(x, z);
                if (x < plot.maxX() && Math.abs(ground - followed(x + 1, z)) > MOST_CUT || z < plot.maxZ() && Math.abs(ground - followed(x, z + 1)) > MOST_CUT) {
                    return JoinRefusal.UNEVEN;
                }
            }
        }
        if (terrain.isNearCaveRoom(piece.box())) {
            return JoinRefusal.CAVE;
        }
        terrain.expectCavesUnder(List.of(plot));
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (terrain.hole(x, followed(x, z), z) > LayoutTerrain.MAX_HOLE) {
                    return JoinRefusal.HOLLOW;
                }
            }
        }
        return null;
    }
}
