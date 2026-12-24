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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

@Description("Steps up from this spot, straight or winding. They paint with the part's own role, and railings with the fence role.")
public final class PartSteps implements BuiltPart {
    private static final int HEADROOM = 3;

    @Description("Straight or winding.")
    private StepsShape shape = StepsShape.STRAIGHT;

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks it climbs.")
    private ProceduralValue height = ProceduralValue.constant(5);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from side to side. For winding steps, blocks from the post to the outside.")
    private ProceduralValue width = ProceduralValue.constant(2);

    @Description("If true straight steps stand on solid blocks down to the ground.")
    private boolean solid = true;

    @Description("If true straight steps have a railing on both sides.")
    private boolean railing = false;

    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        int climb = Rolled.blocks(height, 5, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        int wide = Rolled.blocks(width, 2, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        return shape == StepsShape.SPIRAL ? winding(site, climb, Math.min(wide, PackLimits.MAX_SPIRAL_STEPS)) : straight(site, climb, wide);
    }

    private BuildBox straight(BuildSite site, int climb, int wide) {
        BuildBox across = site.standing(wide, climb, 1);
        int minX = across.minX();
        int maxX = across.maxX();
        for (int step = 0; step < climb; step++) {
            for (int x = minX; x <= maxX; x++) {
                site.put(x, step, -step, BuildBlock.of(null, BlockShape.facing(BlockForm.STAIRS, BlockFace.NORTH)));
                for (int y = solid ? 0 : step - 1; y >= 0 && y < step; y++) {
                    site.put(x, y, -step, solid ? BuildBlock.of(null) : BuildBlock.of(null, BlockShape.facing(BlockForm.STAIRS, BlockFace.SOUTH).onUpperHalf()));
                }
                for (int y = step + 1; y <= step + HEADROOM; y++) {
                    site.clear(x, y, -step);
                }
            }
            for (int x : railing ? new int[]{minX - 1, maxX + 1} : new int[0]) {
                for (int y = solid ? 0 : step; y <= step; y++) {
                    site.put(x, y, -step, BuildBlock.of(null));
                }
                site.put(x, step + 1, -step, BuildBlock.of(BuildRole.FENCE.key(), BlockShape.of(BlockForm.FENCE)));
            }
        }
        int side = railing ? 1 : 0;
        return new BuildBox(minX - side, 0, 1 - climb, maxX + side, climb - 1 + side, 0);
    }

    /** Half-block steps around the post, starting at the front and turning left on the way up. */
    private BuildBox winding(BuildSite site, int climb, int reach) {
        int perTurn = 2 * (reach == 1 ? HEADROOM + 1 : HEADROOM + 2);
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                for (int y = 0; y < climb + HEADROOM; y++) {
                    if (x == 0 && z == 0) {
                        if (y < climb) {
                            site.put(x, y, z, BuildBlock.of(null, BlockShape.facing(BlockForm.FULL, BlockFace.UP)));
                        }
                    } else {
                        site.clear(x, y, z);
                    }
                }
            }
        }
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                if (x == 0 && z == 0) {
                    continue;
                }
                double turn = Math.atan2(x, z) / (2 * Math.PI);
                int first = 1 + (int) Math.floor((turn < 0 ? turn + 1 : turn) * perTurn + 1e-6);
                for (int halves = first; halves <= 2 * climb; halves += perTurn) {
                    BlockShape slab = BlockShape.of(BlockForm.SLAB);
                    site.put(x, (halves - 1) / 2, z, BuildBlock.of(null, halves % 2 == 0 ? slab.onUpperHalf() : slab));
                }
            }
        }
        return new BuildBox(-reach, 0, -reach, reach, climb - 1, reach);
    }
}
