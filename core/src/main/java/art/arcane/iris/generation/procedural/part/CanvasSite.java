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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.generation.procedural.built.BuildSite;

import java.util.List;
import java.util.function.Predicate;

/**
 * Draws a built part onto the canvas from its spot.
 *
 * @param canvasParent the box the parent fills, in canvas positions; null when it has none
 * @param conditions   whether a condition holds for the variant
 */
record CanvasSite(PartCanvas canvas, PartFill fill, int originX, int originY, int originZ, BuildBox canvasParent,
                  Predicate<ProceduralCondition> conditions) implements BuildSite {
    static CanvasSite at(PartSpot spot, PartCanvas canvas, PartFill fill, BuildBox canvasParent, Predicate<ProceduralCondition> conditions) {
        return new CanvasSite(canvas, fill, (int) Math.round(spot.origin()[0]), (int) Math.round(spot.origin()[1]),
                (int) Math.round(spot.origin()[2]), canvasParent, conditions);
    }

    BuildBox onCanvas(BuildBox box) {
        return moved(box, originX, originY, originZ);
    }

    @Override
    public boolean has(int x, int y, int z) {
        return canvas.has(originX + x, originY + y, originZ + z);
    }

    @Override
    public boolean isUncut(int x, int y, int z) {
        BuildBlock block = canvas.built(PartCanvas.key(originX + x, originY + y, originZ + z));
        return has(x, y, z) && (block == null || block.shape().form() == BlockForm.FULL);
    }

    @Override
    public boolean put(int x, int y, int z, BuildBlock block) {
        int canvasX = originX + x;
        int canvasY = originY + y;
        int canvasZ = originZ + z;
        PartFill painted = block.role() == null ? fill : fill.withRole(canvas.role(block.role()));
        if (!painted.place(canvasX, canvasY, canvasZ, 0, 0, PartCanvas.Axis.NONE)) {
            return false;
        }
        canvas.build(PartCanvas.key(canvasX, canvasY, canvasZ), block);
        return true;
    }

    @Override
    public void remove(int x, int y, int z) {
        if (originY + y < 0) {
            clear(x, y, z);
        } else {
            canvas.remove(PartCanvas.key(originX + x, originY + y, originZ + z));
        }
    }

    @Override
    public void clear(int x, int y, int z) {
        canvas.clear(originX + x, originY + y, originZ + z);
    }

    @Override
    public void spare(int x, int y, int z) {
        if (has(x, y, z)) {
            canvas.spare(PartCanvas.key(originX + x, originY + y, originZ + z));
        }
    }

    @Override
    public void indoors(int x, int y, int z) {
        canvas.indoors(PartCanvas.key(originX + x, originY + y, originZ + z));
    }

    @Override
    public void corners(List<int[]> tops) {
        canvas.corners(tops.stream().map(top -> PartCanvas.key(originX + top[0], originY + top[1], originZ + top[2])).toList());
    }

    @Override
    public void anchor(String name, int x, int y, int z, BlockFace facing) {
        canvas.anchor(new PartCanvas.CanvasAnchor(name, PartCanvas.key(originX + x, originY + y, originZ + z), facing));
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        return conditions.test(condition);
    }

    @Override
    public BuildBox parent() {
        return canvasParent == null ? null : moved(canvasParent, -originX, -originY, -originZ);
    }

    private static BuildBox moved(BuildBox box, int x, int y, int z) {
        return new BuildBox(box.minX() + x, box.minY() + y, box.minZ() + z, box.maxX() + x, box.maxY() + y, box.maxZ() + z);
    }
}
