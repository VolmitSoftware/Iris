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

import art.arcane.iris.structure.layout.GroundColumn.Kind;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * The moat around a wall: one closed ring with its water at one level, cut into the ground where that is higher and banked up
 * where it is lower. Where the land does not allow that there is none.
 */
final class MoatRing {
    /** How far the ground beside it may rise over the water, and how far a bank may be raised over the ground. */
    private static final int MAX_CUT = 8;
    private static final int MAX_BANK = 3;
    /** How far its outer bank stands over the water before the land rises from there. */
    private static final int BANK = 2;
    private static final int NONE = Integer.MIN_VALUE;
    private static final double BUILT_UP = 0.6D;
    private static final double CUT = 0.9D;
    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final LayoutDraft draft;
    private final LayoutTerrain terrain;
    private final WallTrace trace;
    /** The height of the ground beside it, and of a lake or river it runs into, whose level it shares. */
    private final IntArrayList banks = new IntArrayList();
    private int river = NONE;
    /** The columns one gets to from outside without crossing it. */
    private final LongOpenHashSet outside = new LongOpenHashSet();
    private final int water;

    MoatRing(LayoutDraft draft, LayoutTerrain terrain, WallTrace trace) {
        this.draft = draft;
        this.terrain = terrain;
        this.trace = trace;
        this.water = settled();
    }

    /** The height of its water. */
    int water() {
        return water;
    }

    boolean isDug(int x, int z) {
        return water != NONE && trace.isMoat(x, z);
    }

    /** Raises the strip between the wall and the water where it lies lower than that, and shores it up where it lies high above. */
    void raiseBerm(GroundSurface shored) {
        LayoutBounds area = trace.area();
        for (int x = area.minX(); water != NONE && x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (trace.isMoat(x, z) || !trace.isFree(x, z) || trace.out(x, z) <= 0 || outside.contains(GroundWorks.key(x, z)) || !canMove(x, z)) {
                    continue;
                }
                int ground = draft.ground(x, z);
                GroundColumn planned = draft.column(x, z);
                int headroom = planned == null ? 0 : planned.headroom();
                if (ground <= water) {
                    draft.shape(x, z, new GroundColumn(water + 1, Kind.GROUND, GroundSurface.BARE, headroom));
                } else if (ground > water + BANK) {
                    draft.shape(x, z, new GroundColumn(ground, Kind.GROUND, shored, headroom));
                }
            }
        }
    }

    /** Levels the land right outside just over the water, for the rest of it to slope down or up to. */
    void raiseBank(int headroom) {
        LayoutBounds area = trace.area().grown(1);
        for (int x = area.minX(); water != NONE && x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (!outside.contains(GroundWorks.key(x, z)) || !isBeside(x, z) || !canMove(x, z)) {
                    continue;
                }
                int ground = draft.ground(x, z);
                int level = draft.isShaped(x, z) ? Math.max(ground, water + 1) : Math.clamp(ground, water + 1, water + BANK);
                GroundColumn planned = draft.column(x, z);
                draft.shape(x, z, planned == null ? new GroundColumn(level, Kind.GROUND, GroundSurface.NATURAL, headroom)
                        : new GroundColumn(level, planned.kind(), planned.surface(), planned.headroom(), planned.fence()));
            }
        }
    }

    private boolean isBeside(int x, int z) {
        for (int[] side : AROUND) {
            if (trace.isMoat(x + side[0], z + side[1])) {
                return true;
            }
        }
        return false;
    }

    /** Whether the ground can be moved; what stands on it, or water, keeps it as it is. */
    private boolean canMove(int x, int z) {
        return !terrain.isWater(x, z) && !draft.isOccupied(x, z) && !draft.isWay(x, z);
    }

    /** The level that moves the least earth, or {@link #NONE}. */
    private int settled() {
        LayoutBounds area = trace.area();
        int highest = NONE;
        int limit = Integer.MAX_VALUE;
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (!trace.isMoat(x, z)) {
                    continue;
                }
                highest = Math.max(highest, draft.ground(x, z));
                for (int[] side : WallDrawing.SIDES) {
                    int besideX = x + side[0];
                    int besideZ = z + side[1];
                    if (trace.isMoat(besideX, besideZ)) {
                        continue;
                    }
                    int ground = draft.ground(besideX, besideZ);
                    if (terrain.isWater(besideX, besideZ)) {
                        int surface = terrain.waterSurface(besideX, besideZ);
                        if (river != NONE && river != surface) {
                            return NONE;
                        }
                        river = surface;
                    } else {
                        banks.add(ground);
                        limit = Math.min(limit, ground - 1 + (canMove(besideX, besideZ) ? MAX_BANK : 0));
                    }
                }
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            limit = Math.min(limit, draft.ground(spot.gate().x(), spot.gate().z()) - 2);
        }
        for (int ground : banks) {
            highest = Math.max(highest, ground);
        }
        if (highest == NONE || highest - MAX_CUT > limit || river != NONE && (river > limit || river < highest - MAX_CUT) || !isClosed()) {
            return NONE;
        }
        int best = river;
        double least = Double.MAX_VALUE;
        for (int level = highest - MAX_CUT; river == NONE && level <= limit; level++) {
            double cost = 0;
            for (int ground : banks) {
                int up = Math.max(0, level + 1 - ground);
                cost += up * up * BUILT_UP + Math.max(0, ground - level - BANK) * CUT;
            }
            if (cost < least) {
                least = cost;
                best = level;
            }
        }
        return best;
    }

    /** Whether nobody gets to the wall or behind it without crossing it. */
    private boolean isClosed() {
        LayoutBounds area = trace.area().grown(1);
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            reach(x, area.minZ(), next);
            reach(x, area.maxZ(), next);
        }
        for (int z = area.minZ(); z <= area.maxZ(); z++) {
            reach(area.minX(), z, next);
            reach(area.maxX(), z, next);
        }
        while (!next.isEmpty()) {
            long at = next.dequeueLong();
            if (!trace.isFree(GroundWorks.x(at), GroundWorks.z(at)) || trace.line().contains(GroundWorks.x(at), GroundWorks.z(at))) {
                return false;
            }
            for (int[] side : AROUND) {
                int x = GroundWorks.x(at) + side[0];
                int z = GroundWorks.z(at) + side[1];
                if (area.contains(x, z)) {
                    reach(x, z, next);
                }
            }
        }
        return true;
    }

    private void reach(int x, int z, LongArrayFIFOQueue next) {
        boolean isPart = trace.isMoat(x, z) || river != NONE && terrain.isWater(x, z) && terrain.waterSurface(x, z) == river;
        if (!isPart && outside.add(GroundWorks.key(x, z))) {
            next.enqueue(GroundWorks.key(x, z));
        }
    }
}
