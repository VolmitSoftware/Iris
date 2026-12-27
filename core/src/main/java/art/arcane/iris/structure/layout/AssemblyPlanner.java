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

import art.arcane.iris.structure.layout.FittedPiece.Footing;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Plans one site of an {@link IrisAssemblyLayout}: joins its pieces a few times over and keeps the largest. */
final class AssemblyPlanner {
    private static final int ATTEMPTS = 12;
    private static final long GROW_SALT = 307L;
    private static final long GROW_STRIDE = 7_919L;
    private static final long CAP_SALT = 401L;
    private static final long DRAW_SALT = 601L;
    /** Trees are cleared this high around the pieces. */
    private static final int HEADROOM = 4;
    /** Nothing of the land reaches higher than this over its ground, in blocks. */
    private static final int TALLEST_TREE = 40;

    private final AssemblySetting set;
    private final LayoutContext context;

    AssemblyPlanner(IrisAssemblyLayout settings, LayoutContext context) {
        this.set = new AssemblySetting(settings, context);
        this.context = context;
    }

    LayoutPlan plan() {
        JoinDraw starts = JoinDraw.starts(set.layout, context.pieces());
        if (starts.isEmpty()) {
            return context.refuse(LayoutRefusal.NO_OBJECTS);
        }
        AssemblyLand land = new AssemblyLand(set);
        JoinLog log = context.log();
        AssemblyGrowth best = null;
        int closest = 0;
        // Looking for a cave wall again and again would find one at many more places.
        boolean isOver = false;
        for (int attempt = 0; attempt < ATTEMPTS && !isOver && (best == null || best.pieces().size() < set.count); attempt++) {
            log.begin();
            AssemblyGrowth growth = new AssemblyGrowth(set, land, attempt, context.seed() + GROW_SALT + attempt * GROW_STRIDE, log);
            JoinRefusal refusal = growth.start(starts);
            if (refusal == null) {
                growth.grow();
            } else {
                context.skip(refusal.ofSite());
                isOver = refusal.ofSite() == LayoutRefusal.NOT_AT_A_CAVE;
            }
            int size = growth.pieces().size();
            if (growth.isComplete() && (best == null || size > best.pieces().size())) {
                best = growth;
                log.keep();
            } else if (best == null && size >= closest) {
                closest = size;
                log.keep();
            }
        }
        if (best == null) {
            return closest == 0 ? null : context.refuse(LayoutRefusal.NO_ROOM);
        }
        best.cap(context.seed() + CAP_SALT);
        return draft(best);
    }

    private LayoutPlan draft(AssemblyGrowth growth) {
        LayoutDraft draft = new LayoutDraft(context);
        List<FittedPiece> all = new ArrayList<>(growth.pieces());
        all.addAll(growth.caps());
        level(draft, all.stream().filter(piece -> piece.footing() == Footing.GROUND).toList());
        RNG rng = DungeonSetting.random(context.seed() + DRAW_SALT);
        for (FittedPiece piece : all) {
            if (piece.isFollowing()) {
                draft.drape(new SizedPiece(piece.option(), piece.option().size(), context.style()), piece.x(), piece.z(), piece.front(), rng.nextLong());
            } else {
                draft.place(piece.option().key(), piece.option().size(), piece.x(), piece.y(), piece.z(), piece.front(), context.style(), rng.nextLong());
            }
            if (piece.footing() == Footing.FREE) {
                clear(draft, piece.box());
            }
        }
        LayoutBox space = space(all);
        draft.draw(new AssemblyDrawing(set, List.copyOf(growth.pieces()), List.copyOf(growth.caps()), draft::ground, context.seed() + DRAW_SALT), space.columns(),
                context.x(), 0, context.z(), space.minY(), space.maxY(), context.style(), rng.nextLong());
        FittedPiece start = growth.pieces().getFirst();
        LayoutBox doorstep = start.doorstep();
        if (doorstep != null) {
            draft.knownAt(Math.floorDiv(doorstep.columns().minX() + doorstep.columns().maxX(), 2), start.ground(), Math.floorDiv(doorstep.columns().minZ() + doorstep.columns().maxZ(), 2));
        }
        return draft.finish();
    }

    private static void level(LayoutDraft draft, List<FittedPiece> standing) {
        for (FittedPiece piece : standing) {
            draft.pad(piece.box().columns().grown(1), piece.ground(), GroundSurface.NATURAL, HEADROOM);
            if (piece.doorstep() != null) {
                draft.pad(piece.doorstep().columns(), piece.ground(), GroundSurface.NATURAL, HEADROOM);
            }
        }
        for (FittedPiece piece : standing) {
            draft.pad(piece.box().columns(), piece.ground(), GroundSurface.BARE, piece.option().size().height());
        }
        if (!standing.isEmpty()) {
            draft.soften();
        }
    }

    /** Keeps trees out of a piece that does not stand on the ground. */
    private static void clear(LayoutDraft draft, LayoutBox box) {
        for (int x = box.columns().minX(); x <= box.columns().maxX(); x++) {
            for (int z = box.columns().minZ(); z <= box.columns().maxZ(); z++) {
                int ground = draft.ground(x, z);
                if (box.maxY() > ground && box.minY() - ground <= TALLEST_TREE) {
                    draft.clear(x, z, box.maxY());
                }
            }
        }
    }

    /** All of the pieces and the row around them, which is closed off against caves. */
    private LayoutBox space(List<FittedPiece> all) {
        LayoutBounds columns = all.getFirst().box().columns();
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (FittedPiece piece : all) {
            columns = columns.union(piece.box().columns());
            minY = Math.min(minY, piece.box().minY() - 1);
            maxY = Math.max(maxY, piece.footing() == Footing.BURIED ? piece.box().maxY() + 1 : piece.box().maxY());
        }
        return new LayoutBox(columns.grown(1), minY, maxY);
    }
}
