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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

/** An assembly's settings with what one site rolled of them, shared by every attempt at it. */
final class AssemblySetting {
    private static final long SIZE_SALT = 101L;
    private static final int CORNERS = 4;

    final IrisAssemblyLayout layout;
    final LayoutContext context;
    final int count;
    /** With fewer pieces the site is not placed. */
    final int least;
    final int depth;
    final int cover;
    /** How many of the lowest corners of a buried start lie in a cave. */
    private final int leastCorners;
    private final int mostCorners;

    AssemblySetting(IrisAssemblyLayout layout, LayoutContext context) {
        this.layout = layout;
        this.context = context;
        RNG sizes = DungeonSetting.random(context.seed() + SIZE_SALT);
        int required = 1 + layout.getPieces().stream().mapToInt(piece -> Math.clamp(piece.getMin(), 0, PackLimits.MAX_LAYOUT_COPIES)).sum();
        this.count = Math.min(PackLimits.MAX_ASSEMBLY_PIECES, Math.max(required, pieces(layout.getCount(), sizes)));
        this.least = Math.min(count, (int) Math.round(Math.max(1, layout.getCount().lowest())));
        this.depth = DungeonSetting.roll(layout.getDepth(), sizes, 0, PackLimits.MIN_ASSEMBLY_DEPTH, PackLimits.MAX_ASSEMBLY_DEPTH);
        this.cover = Math.clamp(layout.getCover(), PackLimits.MIN_ASSEMBLY_COVER, PackLimits.MAX_ASSEMBLY_COVER);
        this.leastCorners = corners(layout.getOpenCorners().lowest());
        this.mostCorners = corners(layout.getOpenCorners().highest());
    }

    private static int corners(double count) {
        return (int) Math.round(Math.clamp(count, PackLimits.MIN_OPEN_CORNERS, PackLimits.MAX_OPEN_CORNERS));
    }

    /** What is wrong with the number of corners of a buried start that lie in a cave; null when nothing is. */
    JoinRefusal refusesCorners(LayoutBox start) {
        LayoutTerrain terrain = context.terrain();
        if (mostCorners == 0 || !terrain.showsCaves()) {
            return null;
        }
        LayoutBounds plot = start.columns();
        int open = 0;
        // Each corner may cost a chunk of caves, so the last ones are left out once they cannot change anything.
        for (int corner = 0; corner < CORNERS; corner++) {
            open += terrain.isCave((corner & 1) == 0 ? plot.minX() : plot.maxX(), start.minY(), (corner & 2) == 0 ? plot.minZ() : plot.maxZ()) ? 1 : 0;
            if (open > mostCorners) {
                return JoinRefusal.MANY_CORNERS;
            }
            if (open + CORNERS - 1 - corner < leastCorners) {
                return JoinRefusal.FEW_CORNERS;
            }
        }
        return null;
    }

    private static int pieces(ProceduralValue count, RNG sizes) {
        return DungeonSetting.roll(count, sizes, 0, PackLimits.MIN_ASSEMBLY_PIECES, PackLimits.MAX_ASSEMBLY_PIECES);
    }

    /** Whether the object is meant to stand in the open, its lowest layers in the ground, instead of under it. */
    boolean isOnSurface(IrisLayoutPiece piece) {
        return isOnSurface(layout, piece);
    }

    static boolean isOnSurface(IrisAssemblyLayout layout, IrisLayoutPiece piece) {
        return !layout.isBuried() || piece.getSink() > 0;
    }
}
