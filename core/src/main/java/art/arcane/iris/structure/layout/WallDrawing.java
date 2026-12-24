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
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.structure.layout.Masonry.Stone;

import java.util.ArrayList;
import java.util.List;

/** What the parts of a wall share while they are drawn: the ground, the blocks, and how feet and battlements are made. */
final class WallDrawing {
    static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    static final BlockFace[] FACES = {BlockFace.EAST, BlockFace.WEST, BlockFace.SOUTH, BlockFace.NORTH};
    /** How far a foundation may reach down to the ground beside it. */
    private static final int MAX_FOUNDATION = 24;
    private static final int MAX_FOOT = 5;
    private static final int POST_FOOT = 2;
    private static final double FOOT_PER_BLOCK = 0.18D;

    final LayoutDraft draft;
    final LayoutTerrain terrain;
    final IrisLayoutWall settings;
    final WallMaterials materials;
    final Masonry masonry = new Masonry();
    private final List<int[]> merlons = new ArrayList<>();

    WallDrawing(LayoutContext context, LayoutDraft draft, IrisLayoutWall settings) {
        this.draft = draft;
        this.terrain = context.terrain();
        this.settings = settings;
        this.materials = WallMaterials.of(settings, context.style().theme());
    }

    /** The height of the lowest block a column of masonry needs to show no earth under it on any side. */
    int base(int x, int z) {
        int own = draft.ground(x, z);
        int lowest = own;
        for (int besideX = x - 1; besideX <= x + 1; besideX++) {
            for (int besideZ = z - 1; besideZ <= z + 1; besideZ++) {
                lowest = Math.min(lowest, draft.ground(besideX, besideZ));
            }
        }
        return Math.max(lowest, own - MAX_FOUNDATION) + 1;
    }

    /** Tells which columns something stands on. */
    interface Standing {
        boolean stands(int x, int z);
    }

    /** Stairs on a column beside something that turn their high side to it, around its corners too; null when it touches nothing. */
    static BlockShape against(int x, int z, Standing standing) {
        for (BlockFace face : FACES) {
            BlockFace right = face.turned(1);
            if (standing.stands(x + face.stepX(), z + face.stepZ()) && !standing.stands(x - right.stepX(), z - right.stepZ())) {
                BlockShape stairs = BlockShape.facing(BlockForm.STAIRS, face);
                return standing.stands(x + right.stepX(), z + right.stepZ()) ? stairs.with("shape", "inner_right") : stairs;
            }
        }
        for (BlockFace face : FACES) {
            BlockFace right = face.turned(1);
            if (standing.stands(x + face.stepX() + right.stepX(), z + face.stepZ() + right.stepZ())) {
                return BlockShape.facing(BlockForm.STAIRS, face).with("shape", "outer_right");
            }
        }
        return null;
    }

    /**
     * A log that stands upright. It only reaches a few blocks under the ground the walk was made for and masonry holds it up
     * from there, so a palisade down a slope does not end in a cliff of timber.
     */
    void post(int x, int z, int walk, int from, int to) {
        int foot = Math.min(walk - settings.getHeight() - POST_FOOT, to + 1);
        masonry.fill(x, z, from, foot - 1, materials.base());
        masonry.fill(x, z, Math.max(from, foot), to, materials.main().cut(BlockShape.facing(BlockForm.FULL, BlockFace.UP)));
    }

    /** Spreads the foot of a wall that rises to {@code top} over a column beside it, unless that is on the brink of a drop. */
    void foot(int x, int z, int top, BlockShape against) {
        int ground = draft.ground(x, z);
        if (terrain.isWater(x, z) || ground - base(x, z) > MAX_FOOT) {
            return;
        }
        int foot = Math.clamp(Math.round((top - ground) * FOOT_PER_BLOCK), 1, MAX_FOOT);
        masonry.fill(x, z, base(x, z), ground + foot - 1, materials.trim());
        masonry.put(x, ground + foot, z, materials.trim().cut(against));
    }

    /**
     * One column of battlements or of the plain ledge that takes their place.
     *
     * @param floor     the height of the floor it guards
     * @param merlon    whether it is one of the raised pieces
     * @param overhangs whether it stands out in front of the wall
     * @param braced    whether a corbel holds it, when it does
     * @param against   that corbel
     */
    void battlement(int x, int z, int floor, boolean merlon, boolean overhangs, boolean braced, BlockShape against) {
        if (overhangs) {
            corbel(x, z, floor, braced, against);
        }
        masonry.putLoose(x, floor + 1, z, materials.main());
        if (merlon && settings.getBattlements() != WallBattlements.NONE) {
            masonry.putLoose(x, floor + 2, z, materials.main());
            merlons.add(new int[]{x, floor + 2, z});
        }
    }

    /** Ends the raised pieces in points or spikes, once all of them stand. */
    void pointBattlements() {
        if (settings.getBattlements() != WallBattlements.POINTED && settings.getBattlements() != WallBattlements.SPIKED) {
            return;
        }
        for (int[] merlon : merlons) {
            int x = merlon[0];
            int y = merlon[1];
            int z = merlon[2];
            if (!masonry.isLoose(x, y, z) || masonry.has(x, y + 1, z) && !masonry.isLoose(x, y + 1, z)) {
                continue;
            }
            masonry.putLoose(x, y + 1, z, settings.getBattlements() == WallBattlements.SPIKED ? materials.roofs().get(BuildRole.FINIAL).cut(BlockShape.of(BlockForm.FENCE)) : pointed(x, y, z));
        }
    }

    /** Half of a point beside the other half, or a post on a piece that stands alone. */
    private Stone pointed(int x, int y, int z) {
        BlockFace beside = null;
        for (BlockFace face : FACES) {
            if (masonry.isLoose(x + face.stepX(), y, z + face.stepZ())) {
                if (beside != null) {
                    return materials.main();
                }
                beside = face;
            }
        }
        return beside == null ? materials.main().cut(BlockShape.of(BlockForm.WALL)) : stairs(materials.main(), beside);
    }

    /** What carries a column that stands out in front of the wall. */
    void corbel(int x, int z, int y, boolean braced, BlockShape against) {
        masonry.put(x, y, z, materials.trim().cut(braced ? against.onUpperHalf() : BlockShape.of(BlockForm.SLAB).onUpperHalf()));
    }

    Stone stairs(Stone stone, BlockFace up) {
        return up == null ? stone : stone.cut(BlockShape.facing(BlockForm.STAIRS, up));
    }

    static BlockFace face(double stepX, double stepZ) {
        return Math.abs(stepX) > Math.abs(stepZ) ? stepX > 0 ? BlockFace.EAST : BlockFace.WEST : stepZ > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }
}
