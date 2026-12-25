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

    final IrisAssemblyLayout layout;
    final LayoutContext context;
    final int count;
    /** With fewer pieces the site is not placed. */
    final int least;
    final int depth;
    final int cover;

    AssemblySetting(IrisAssemblyLayout layout, LayoutContext context) {
        this.layout = layout;
        this.context = context;
        RNG sizes = DungeonSetting.random(context.seed() + SIZE_SALT);
        int required = 1 + layout.getPieces().stream().mapToInt(piece -> Math.clamp(piece.getMin(), 0, PackLimits.MAX_LAYOUT_COPIES)).sum();
        this.count = Math.min(PackLimits.MAX_ASSEMBLY_PIECES, Math.max(required, pieces(layout.getCount(), sizes)));
        this.least = Math.min(count, (int) Math.round(Math.max(1, layout.getCount().lowest())));
        this.depth = DungeonSetting.roll(layout.getDepth(), sizes, 0, PackLimits.MIN_ASSEMBLY_DEPTH, PackLimits.MAX_ASSEMBLY_DEPTH);
        this.cover = Math.clamp(layout.getCover(), PackLimits.MIN_ASSEMBLY_COVER, PackLimits.MAX_ASSEMBLY_COVER);
    }

    private static int pieces(ProceduralValue count, RNG sizes) {
        return DungeonSetting.roll(count, sizes, 0, PackLimits.MIN_ASSEMBLY_PIECES, PackLimits.MAX_ASSEMBLY_PIECES);
    }

    /** Whether the object stands in the open, its lowest layers in the ground, instead of under it. */
    boolean isOnSurface(FittedPiece piece) {
        return isOnSurface(piece.option().entry());
    }

    boolean isOnSurface(IrisLayoutPiece piece) {
        return isOnSurface(layout, piece);
    }

    static boolean isOnSurface(IrisAssemblyLayout layout, IrisLayoutPiece piece) {
        return !layout.isBuried() || piece.getSink() > 0;
    }
}
