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
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

/** Lays out the fields and gardens of a town on their land: soil, rows, what grows, what stands there and the fence. */
final class TownFields {
    private static final double SOIL_WEAR = 0.9D;
    private static final double PLANT_WEAR = 1.2D;
    private static final double FENCE_WEAR = 0.8D;

    private final LayoutContext context;
    private final LayoutDraft draft;
    private final GroundWear wear;
    private final int clearance;

    TownFields(LayoutContext context, LayoutDraft draft, GroundWear wear, int clearance) {
        this.context = context;
        this.draft = draft;
        this.wear = wear;
        this.clearance = clearance;
    }

    void lay(TownPlanner.Worked worked) {
        IrisTownField field = worked.field();
        LayoutBounds bounds = worked.bounds();
        IrisLayoutFence fence = field.getFence();
        LayoutBounds inside = fence == null ? bounds : bounds.grown(-1);
        boolean across = worked.plot().front().stepX() == 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                int y = worked.ground().at(x, z);
                if (!inside.contains(x, z)) {
                    draft.shape(x, z, new GroundColumn(y, Kind.GROUND, GroundSurface.BARE, clearance, fence(worked, x, z)));
                    continue;
                }
                int row = across ? x - inside.minX() : z - inside.minZ();
                boolean furrow = field.getFurrow() != null && worked.ground().isLevel(x, z) && row % (field.getFurrowSpacing() + 1) == field.getFurrowSpacing()
                        && row != (across ? inside.width() : inside.depth()) - 1;
                boolean worn = wear.takes(x, z, SOIL_WEAR);
                boolean grows = field.getPlants() != null && !furrow && !wear.takes(x, z, PLANT_WEAR) && wear.noise().grain(x, z ^ 0x33) < field.getPlanted();
                GroundSurface soil = worn || field.getGround() == null ? grows || field.getPlants() != null && !worn ? GroundSurface.BARE : GroundSurface.NATURAL
                        : GroundSurface.paved(field.getGround());
                draft.shape(x, z, new GroundColumn(y, Kind.GROUND, furrow && !worn ? GroundSurface.paved(field.getFurrow()) : soil, clearance,
                        grows ? new GroundFence(field.getPlants(), 1, false) : null));
            }
        }
        furnish(worked, inside);
    }

    /** What stands on an outermost column; null at the gate, along the house and where the fence has fallen. */
    private GroundFence fence(TownPlanner.Worked worked, int x, int z) {
        IrisLayoutFence fence = worked.field().getFence();
        TownPlot plot = worked.plot();
        LayoutBounds bounds = worked.bounds();
        BlockFace front = plot.front();
        int sideways = (x - plot.x()) * front.turned(1).stepX() + (z - plot.z()) * front.turned(1).stepZ();
        boolean onFront = switch (front) {
            case NORTH -> z == bounds.minZ();
            case EAST -> x == bounds.maxX();
            case WEST -> x == bounds.minX();
            default -> z == bounds.maxZ();
        };
        boolean corner = (x == bounds.minX() || x == bounds.maxX()) && (z == bounds.minZ() || z == bounds.maxZ());
        int fromGate = onFront && !worked.garden() ? 2 * Math.abs(sideways) - fence.getGate() + 1 : Integer.MAX_VALUE;
        if (onFront && worked.garden() && (!corner || sideways > 0) || fromGate <= 0 && fence.getGate() > 0 || wear.takes(x, z, FENCE_WEAR)) {
            return null;
        }
        int spacing = Math.max(PackLimits.MIN_FENCE_POST_SPACING, fence.getPostSpacing());
        boolean post = corner || onFront && fromGate <= 2 || Math.floorMod(x - bounds.minX() + z - bounds.minZ(), spacing) == 0;
        return fence.getPosts() == null || !post ? new GroundFence(fence.getBlocks(), fence.getHeight()) : new GroundFence(fence.getPosts(), fence.getHeight() + 1);
    }

    /** Sets objects out in rows over the inside. */
    private void furnish(TownPlanner.Worked worked, LayoutBounds inside) {
        PieceDraw draw = new PieceDraw(worked.field().getObjects(), context.pieces());
        if (draw.isEmpty()) {
            return;
        }
        RNG rng = new RNG(worked.seed());
        int size = Math.max(draw.width(), draw.depth());
        int step = size + worked.field().getObjectSpacing();
        int columns = (inside.width() + worked.field().getObjectSpacing()) / step;
        int rows = (inside.depth() + worked.field().getObjectSpacing()) / step;
        int west = inside.minX() + (inside.width() - columns * step + worked.field().getObjectSpacing()) / 2 + size / 2;
        int north = inside.minZ() + (inside.depth() - rows * step + worked.field().getObjectSpacing()) / 2 + size / 2;
        for (int index = 0; index < columns * rows; index++) {
            PieceDraw.Option option = draw.draw(rng, PieceDraw.ANYWHERE);
            if (option == null) {
                return;
            }
            int x = west + index % columns * step;
            int z = north + index / columns * step;
            BlockFace front = worked.plot().front();
            PieceSize taken = option.size();
            int y = worked.ground().at(x, z);
            if (draft.isFree(taken.footprint(x, z, front), 0)) {
                draft.pad(taken.footprint(x, z, front), y, GroundSurface.BARE, Math.max(taken.height(), clearance));
                draft.place(option.key(), taken, x, y + 1 - option.entry().getSink(), z, front, context.style(), rng.nextLong());
                draw.place(option);
            }
        }
    }
}
