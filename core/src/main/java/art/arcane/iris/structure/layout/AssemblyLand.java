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

    /** What keeps the piece from standing there; null when it may. Whatever takes long to find out comes last. */
    JoinRefusal refuses(FittedPiece piece, List<FittedPiece> standing) {
        LayoutBox box = piece.box();
        boolean onSurface = set.isOnSurface(piece);
        if (!(onSurface ? yard : underground).contains(box.columns())) {
            return JoinRefusal.OUT_OF_REACH;
        }
        for (FittedPiece other : standing) {
            if (other.box().intersects(box, 0) || other.doorstep() != null && other.doorstep().intersects(box, 0)) {
                return JoinRefusal.OVERLAP;
            }
        }
        if (box.minY() < lowest) {
            return JoinRefusal.TOO_DEEP;
        }
        for (FittedPiece other : standing) {
            if (set.isOnSurface(other) != onSurface && other.box().columns().intersects(box.columns(), LayoutDraft.SOFTEN_REACH)
                    && (onSurface ? piece.ground() - other.box().maxY() : other.ground() - box.maxY()) < set.cover) {
                return JoinRefusal.NO_COVER;
            }
        }
        return onSurface ? refusesOnSurface(piece) : refusesBuried(box);
    }

    private JoinRefusal refusesBuried(LayoutBox box) {
        LayoutBounds columns = box.columns();
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (terrain.ground(x, z) - box.maxY() < set.cover) {
                    return JoinRefusal.NO_COVER;
                }
            }
        }
        return terrain.isNearCaveRoom(box) ? JoinRefusal.CAVE : null;
    }

    private JoinRefusal refusesOnSurface(FittedPiece piece) {
        LayoutBounds plot = piece.box().columns();
        int ground = piece.ground();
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
}
