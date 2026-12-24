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

import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;

/** Digs the ditch around a wall, fills it and lays the bridges to the gates. */
final class MoatDigging {
    private static final int HEADROOM = 4;
    /** How many blocks its sides fall per block. */
    private static final double SIDES = 1.8D;
    private static final int PIERS_APART = 3;

    private final WallDrawing wall;
    private final LayoutDraft draft;
    private final WallTrace trace;
    private final MoatRing ring;
    private final IrisWallMoat settings;

    MoatDigging(WallDrawing wall, WallTrace trace, MoatRing ring) {
        this.wall = wall;
        this.draft = wall.draft;
        this.trace = trace;
        this.ring = ring;
        this.settings = wall.settings.getMoat();
    }

    void dig() {
        LayoutBounds area = trace.area();
        Long2IntLinkedOpenHashMap floors = new Long2IntLinkedOpenHashMap();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (ring.isDug(x, z)) {
                    floors.put(GroundWorks.key(x, z), dig(x, z, Math.toIntExact(Math.round(trace.moatDepth(x, z) * SIDES))));
                }
            }
        }
        if (settings.isWet()) {
            floors.forEach((Long key, Integer floor) -> draft.flood(GroundWorks.x(key), GroundWorks.z(key),
                    new GroundRun(floor + 1, ring.water(), wall.materials.fluid(), BlockShape.FULL, 0)));
        }
        ring.raiseBank(HEADROOM);
        for (WallTrace.GateSpot spot : trace.gates()) {
            layBridge(spot);
        }
    }

    /** @return how deep its floor lies */
    private int dig(int x, int z, int depth) {
        int ground = draft.ground(x, z);
        boolean wet = settings.isWet();
        int floor = wet ? Math.min(ground, ring.water() - Math.clamp(depth, 1, Math.max(1, settings.getDepth() - 1))) : ground - Math.clamp(depth, 1, settings.getDepth());
        draft.shape(x, z, new GroundColumn(floor, Kind.GROUND, wet ? GroundSurface.paved(wall.materials.bed()) : GroundSurface.NATURAL, ground - floor + HEADROOM));
        return floor;
    }

    /** One deck as wide as the road and level with it, from the first column before a gate that is dug or wet to the last, with rails and piers. */
    private void layBridge(WallTrace.GateSpot spot) {
        WallGate gate = spot.gate();
        int first = GateDrawing.first(wall.settings) - 1;
        int last = GateDrawing.last(wall.settings) + 1;
        int near = Integer.MAX_VALUE;
        int far = Integer.MIN_VALUE;
        for (int ahead = spot.front() + 1; ahead < trace.beyond(spot); ahead++) {
            for (int sideways = first; sideways <= last; sideways++) {
                if (isGap(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways))) {
                    near = Math.min(near, ahead);
                    far = ahead;
                }
            }
        }
        int deck = draft.ground(gate.x(), gate.z());
        for (int ahead = near; ahead <= far; ahead++) {
            for (int sideways = first; sideways <= last; sideways++) {
                boolean isRail = sideways == first || sideways == last;
                layPlanks(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways), deck, isRail, isRail && (ahead - near) % PIERS_APART == 1);
            }
        }
    }

    private boolean isGap(int x, int z) {
        return ring.isDug(x, z) || wall.terrain.isWater(x, z);
    }

    private void layPlanks(int x, int z, int deck, boolean isRail, boolean isPier) {
        IrisMaterialPalette planks = wall.materials.bridge().blocks();
        if (ring.isDug(x, z)) {
            GroundColumn dug = draft.column(x, z);
            draft.shape(x, z, new GroundColumn(dug.y(), Kind.GROUND, dug.surface(), deck + HEADROOM - dug.y()));
            if (isPier && dug.y() < deck - 1) {
                draft.raise(x, z, new GroundRun(dug.y() + 1, deck - 1, planks, BlockShape.FULL, 0));
            }
            draft.raise(x, z, new GroundRun(deck, deck, planks, BlockShape.FULL, 0));
        } else {
            draft.shape(x, z, new GroundColumn(deck, wall.terrain.isWater(x, z) ? Kind.DECK : Kind.GROUND, GroundSurface.paved(planks), HEADROOM));
        }
        if (isRail) {
            draft.raise(x, z, new GroundRun(deck + 1, deck + 1, planks, BlockShape.of(BlockForm.FENCE), 0));
        }
    }
}
