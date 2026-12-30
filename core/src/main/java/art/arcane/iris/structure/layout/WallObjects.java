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
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** The objects of the pack that stand on a wall as its towers and gates. */
final class WallObjects {
    private static final long OBJECT_SALT = 571L;
    /** How far the ground under a tower has to stand over the land beside it to show stone, and how wide its rim is, in blocks. */
    private static final int PLINTH = 2;

    private final LayoutContext context;
    private final LayoutDraft draft;
    private final IrisLayoutWall settings;
    private final WallTrace trace;
    private final List<PlannedPiece> towers = new ArrayList<>();
    private final List<PlannedPiece> gateways = new ArrayList<>();

    WallObjects(LayoutContext context, LayoutDraft draft, IrisLayoutWall settings, WallTrace trace) {
        this.context = context;
        this.draft = draft;
        this.settings = settings;
        this.trace = trace;
    }

    /** Places every tower and gate that is an object. A tower stands level with the yard behind it. */
    void place(WallLevels levels) {
        LayoutNoise seeds = new LayoutNoise(context.seed() + OBJECT_SALT);
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (spot.object() != null) {
                WallTower tower = spot.tower();
                LayoutBounds plot = spot.object().size().footprint(tower.x(), tower.z(), tower.inward());
                place(spot.object(), tower.x(), tower.z(), tower.inward(), draft.level(row(plot, tower.inward())), levels.level(spot.step()), seeds, towers);
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            if (spot.object() != null) {
                WallGate gate = spot.gate();
                place(spot.object(), gate.x(), gate.z(), gate.out(), draft.ground(gate.x(), gate.z()), levels.level(spot.step()), seeds, gateways);
            }
        }
    }

    private void place(PieceDraw.Option object, int x, int z, BlockFace front, int ground, int walk, LayoutNoise seeds, List<PlannedPiece> placed) {
        PieceSize size = object.size();
        LayoutBounds plot = size.footprint(x, z, front);
        if (!draft.isFree(plot, 0)) {
            return;
        }
        IrisMaterialPalette stone = WallMaterials.of(settings, context.style().theme()).main().blocks();
        Long2ObjectMap<GroundSurface> road = road(plot);
        ProceduralInputs inputs = context.style().with(WallPlanner.RAMPART, walk - ground);
        long seed = (long) (seeds.grain(x, z) * Long.MAX_VALUE);
        int sink = object.entry().getSink();
        LongOpenHashSet stands = stand(new PlannedPiece(object.key(), x, 1 - sink, z, front, inputs, seed, plot), road, ground, stone, size.height() + WallPlanner.CLEARANCE);
        capPlinth(stands, ground, stone);
        road.forEach((key, surface) -> {
            int roadX = GroundWorks.x(key);
            int roadZ = GroundWorks.z(key);
            draft.shape(roadX, roadZ, draft.column(roadX, roadZ).withSurface(surface.withFill(stone)));
        });
        placed.add(draft.place(object.key(), size, x, ground + 1 - sink, z, front, inputs, seed));
    }

    /**
     * Levels the ground an object stands in and what leads through it. The rest of its plot slopes with the land around it.
     *
     * @param piece as it stands on ground of height 0
     * @return the columns it levelled
     */
    private LongOpenHashSet stand(PlannedPiece piece, Long2ObjectMap<GroundSurface> road, int ground, IrisMaterialPalette stone, int headroom) {
        PieceOutline outline = context.outline(piece);
        LongOpenHashSet stands = new LongOpenHashSet(outline.footing());
        // Eaves and battlements may reach over the edge of the plot.
        outline.passing().keySet().forEach((long column) -> {
            if (piece.plot().contains(GroundWorks.x(column), GroundWorks.z(column))) {
                stands.add(column);
            }
        });
        stands.addAll(road.keySet());
        LongArrayList plot = new LongArrayList();
        for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
            for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                plot.add(GroundWorks.key(x, z));
            }
        }
        draft.stand(plot, stands, column -> new GroundColumn(ground, Kind.GROUND, stands.contains(column) ? GroundSurface.BARE.withFill(stone) : GroundSurface.NATURAL, headroom));
        return stands;
    }

    /** The row of columns before the front of a plot. */
    private static LayoutBounds row(LayoutBounds plot, BlockFace front) {
        return switch (front) {
            case NORTH -> new LayoutBounds(plot.minX(), plot.minZ() - 1, plot.maxX(), plot.minZ() - 1);
            case EAST -> new LayoutBounds(plot.maxX() + 1, plot.minZ(), plot.maxX() + 1, plot.maxZ());
            case WEST -> new LayoutBounds(plot.minX() - 1, plot.minZ(), plot.minX() - 1, plot.maxZ());
            default -> new LayoutBounds(plot.minX(), plot.maxZ() + 1, plot.maxX(), plot.maxZ() + 1);
        };
    }

    /** What the road through a gate is paved with; it goes on over whatever the object leaves free. */
    private Long2ObjectMap<GroundSurface> road(LayoutBounds plot) {
        Long2ObjectMap<GroundSurface> road = new Long2ObjectOpenHashMap<>();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                GroundColumn column = draft.column(x, z);
                if (column != null && column.surface().top() != null) {
                    road.put(GroundWorks.key(x, z), column.surface());
                }
            }
        }
        return road;
    }

    /** Puts stone instead of grass on the rim of what a tower stands in where that lies over the land beside it. */
    private void capPlinth(LongOpenHashSet stands, int ground, IrisMaterialPalette stone) {
        for (long column : stands.toLongArray()) {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            for (int side = 0; side < 4; side++) {
                if (ground - draft.ground(x + LayoutDraft.BESIDE[side][0], z + LayoutDraft.BESIDE[side][1]) >= PLINTH) {
                    capped(x, z, stands, stone);
                    break;
                }
            }
        }
    }

    private void capped(int rimX, int rimZ, LongOpenHashSet stands, IrisMaterialPalette stone) {
        for (int x = rimX - PLINTH; x <= rimX + PLINTH; x++) {
            for (int z = rimZ - PLINTH; z <= rimZ + PLINTH; z++) {
                if (stands.contains(GroundWorks.key(x, z))) {
                    draft.shape(x, z, draft.column(x, z).withSurface(new GroundSurface(stone, stone, false)));
                }
            }
        }
    }

    /** Leads what is drawn of the wall on to the objects that stand on it. */
    void join(WallDrawing wall, LayoutDraft.Columns free, double aged) {
        towers.forEach(piece -> join(new WallJoint(piece, wall.masonry.within(piece.plot(), free, aged), before(piece.plot()), false)));
        gateways.forEach(piece -> join(new WallJoint(piece, wall.masonry.within(piece.plot(), free, aged), new LongOpenHashSet(), true)));
    }

    /** The ground under what the wall has in the plot stays as it is, so nothing slopes away from below it. */
    private void join(WallJoint joint) {
        joint.masonry().forEachRaised((column, runs) -> {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            draft.shape(x, z, draft.column(x, z));
        });
        draft.join(joint);
    }

    /** The columns in and right beside a plot that lie outside of the wall. */
    private LongOpenHashSet before(LayoutBounds plot) {
        LongOpenHashSet before = new LongOpenHashSet();
        for (int x = plot.minX() - 1; x <= plot.maxX() + 1; x++) {
            for (int z = plot.minZ() - 1; z <= plot.maxZ() + 1; z++) {
                double out = trace.out(x, z);
                if (out > 0 && out != WallLine.Nearest.FAR) {
                    before.add(GroundWorks.key(x, z));
                }
            }
        }
        return before;
    }

    /** The tower or gate whose plot the column lies in; null when it lies in none. */
    @Nullable
    PlannedPiece at(int x, int z) {
        return Stream.concat(towers.stream(), gateways.stream()).filter(piece -> piece.plot().contains(x, z)).findFirst().orElse(null);
    }
}
