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
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.structure.layout.CompoundFit.Cloister;
import art.arcane.iris.structure.layout.Masonry.Stone;

/** Draws the covered walk around the garden of a cloister. */
final class CloisterDrawing {
    private static final int COLUMN_SPACING = 3;
    private static final int COLUMN_HEIGHT = 3;
    private static final int OUTER_SPACING = 4;
    /** How far from the middle of a side one may step into the garden. */
    private static final int OPENING = 1;
    /** The size of the pieces it falls to ruin in, and of the stretches that fall together. */
    private static final int BAY = 3;
    private static final int WEAR_PATCH = 11;
    private static final double WEAR_SPREAD = 1.12D;
    /** How much of the wear it takes from the first block that falls to a gap. */
    private static final double WEAR_FALL = 0.26D;

    private final WallDrawing wall;
    private final Cloister cloister;
    private final Stone blocks;
    private final Stone roof;
    private final int ground;

    CloisterDrawing(WallDrawing wall, Cloister cloister, IrisCompoundCloister settings, int ground) {
        this.wall = wall;
        this.cloister = cloister;
        this.blocks = settings.getBlocks() == null ? wall.materials.main() : Stone.of(settings.getBlocks());
        this.roof = settings.getRoof() == null ? wall.materials.bridge() : Stone.of(settings.getRoof());
        this.ground = ground;
    }

    interface Column {
        void visit(int x, int z);
    }

    /** The columns of the low wall between garden and walk, without the gaps one steps through. */
    static void forEachSill(Cloister cloister, Column column) {
        int reach = cloister.garden() + 1;
        for (int along = -reach; along <= reach; along++) {
            if (Math.abs(along) <= OPENING) {
                continue;
            }
            column.visit(cloister.x() + along, cloister.z() - reach);
            column.visit(cloister.x() + along, cloister.z() + reach);
            if (Math.abs(along) < reach) {
                column.visit(cloister.x() - reach, cloister.z() + along);
                column.visit(cloister.x() + reach, cloister.z() + along);
            }
        }
    }

    void draw() {
        LayoutBounds bounds = cloister.bounds();
        int sill = cloister.garden() + 1;
        for (int x = bounds.minX() - 1; x <= bounds.maxX() + 1; x++) {
            for (int z = bounds.minZ() - 1; z <= bounds.maxZ() + 1; z++) {
                int away = Math.max(Math.abs(x - cloister.x()), Math.abs(z - cloister.z()));
                BlockFace out = WallDrawing.face(x - cloister.x(), z - cloister.z());
                int along = out.stepX() == 0 ? x - cloister.x() : z - cloister.z();
                if (away == sill - 1) {
                    wall.masonry.put(x, ground + COLUMN_HEIGHT + 1, z, roof.cut(BlockShape.of(BlockForm.SLAB).onUpperHalf()));
                } else if (away == sill) {
                    drawArcade(x, z, along, out);
                } else if (away > sill && away <= sill + cloister.walk()) {
                    wall.masonry.put(x, ground + COLUMN_HEIGHT + 2, z, roof.cut(BlockShape.of(BlockForm.SLAB).onUpperHalf()));
                } else if (away > sill && isPost(x, z, along, sill + cloister.walk() + 1)) {
                    wall.masonry.fill(x, z, Math.min(wall.base(x, z), ground + 1), ground + COLUMN_HEIGHT + 1, blocks.cut(BlockShape.of(BlockForm.WALL)));
                    wall.masonry.put(x, ground + COLUMN_HEIGHT + 2, z, blocks);
                }
            }
        }
    }

    private void drawArcade(int x, int z, int along, BlockFace out) {
        int half = cloister.garden() + 1;
        int fromEnd = half - Math.abs(along);
        boolean column = fromEnd == 0 || Math.abs(along) == OPENING + 1 || fromEnd % COLUMN_SPACING == 0 && Math.abs(along) > OPENING + 2;
        if (column) {
            wall.masonry.fill(x, z, ground + 1, ground + COLUMN_HEIGHT, blocks);
        } else if (Math.abs(along) > OPENING) {
            wall.masonry.put(x, ground + 1, z, blocks.cut(BlockShape.of(BlockForm.WALL)));
        }
        wall.masonry.put(x, ground + COLUMN_HEIGHT + 1, z, blocks);
        wall.masonry.put(x, ground + COLUMN_HEIGHT + 2, z, Math.abs(along) == half ? roof.cut(BlockShape.of(BlockForm.SLAB))
                : roof.cut(BlockShape.facing(BlockForm.STAIRS, out)));
    }

    /** Whether the roof needs a post there: on its outer edge, where no building carries it and nobody walks. */
    private boolean isPost(int x, int z, int along, int edge) {
        return Math.floorMod(edge - Math.abs(along), OUTER_SPACING) == 0 && Math.abs(along) > OPENING + 1 && !wall.draft.isOccupied(x, z) && !wall.draft.isWay(x, z);
    }

    /** How high a column of a ruined one still stands: whole stretches of the walk come down together. */
    static int left(int x, int z, int highest, int ground, LayoutNoise noise, double decay) {
        double worn = noise.smooth(Math.floorDiv(x, BAY) * BAY, Math.floorDiv(z, BAY) * BAY, WEAR_PATCH);
        return highest - (int) Math.round(Math.clamp((decay * WEAR_SPREAD - worn) / WEAR_FALL, 0, 1) * (highest - ground));
    }
}
