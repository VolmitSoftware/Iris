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

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.CompoundFit.Cloister;
import art.arcane.iris.structure.layout.CompoundFit.Enclosure;
import art.arcane.iris.structure.layout.CompoundYard.Stand;
import art.arcane.iris.structure.layout.CompoundYard.Use;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plans one site of an {@link IrisCompoundLayout}: the smallest walls everything fits into, and what stands inside them. */
final class CompoundPlanner {
    private static final long PIECE_SALT = 641L;
    private static final long WEAR_SALT = 643L;
    private static final long WAY_SALT = 647L;
    private static final int TRIES = 14;
    private static final double GROWTH = 1.13D;
    private static final int CORNER_ROOM = 6;
    /** How much of the road is left whole before it starts to fade out. */
    private static final double ROAD_WHOLE = 0.3D;
    private static final int ROAD_STRAIGHT = 5;
    private static final int PAVED_EDGE = 7;
    private static final double FLOOR_WEAR = 0.8D;
    private static final int WEAR_PATCH = 5;
    /** From here on trees and bushes come back to the yard. */
    private static final double OVERGROWN = 0.35D;

    /** How many other places are tried when the yard leaves the ground too steep for a wall. */
    private static final int MOVES = 3;

    private final IrisCompoundLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final LayoutDraft draft;
    private final LayoutNoise noise;
    private final double decay;
    /** The outlines that turned out too steep. */
    private final Set<List<WallCorner>> steep;
    private final int moves;
    private CompoundFit fit;
    private CompoundYard yard;
    private YardGround ground;

    CompoundPlanner(IrisCompoundLayout settings, LayoutContext context) {
        this(settings, context, new HashSet<>(), 0);
    }

    private CompoundPlanner(IrisCompoundLayout settings, LayoutContext context, Set<List<WallCorner>> steep, int moves) {
        this.settings = settings;
        this.context = context;
        this.terrain = context.terrain();
        this.draft = new LayoutDraft(context);
        this.noise = new LayoutNoise(context.seed() + WEAR_SALT);
        this.decay = context.style().decay().orElse(0);
        this.steep = steep;
        this.moves = moves;
    }

    LayoutPlan plan() {
        CompoundContents contents = CompoundContents.draw(settings, context);
        fit = contents.isEmpty() ? context.refuse(LayoutRefusal.NO_OBJECTS) : arranged(contents);
        if (fit == null) {
            return null;
        }
        yard = fit.yard();
        yard.layWays(settings.getPathWidth(), new LayoutNoise(context.seed() + WAY_SALT));
        ground = new YardGround(yard, settings.getGround());
        level();
        shapeYard();
        RNG rng = new RNG(context.seed() + PIECE_SALT);
        for (Stand stand : fit.stands()) {
            place(stand, ground.at(stand.plot().minX(), stand.plot().minZ()), rng.nextLong());
        }
        pave();
        drawCloister();
        Enclosure outer = fit.enclosures().getFirst();
        fit.enclosures().forEach(this::paveGate);
        layRoad(outer);
        if (!fit.enclosures().stream().allMatch(enclosure -> enclosure.wall().leaveOutTowers())) {
            return moved();
        }
        for (Enclosure enclosure : fit.enclosures().reversed()) {
            enclosure.wall().raise();
        }
        draft.soften();
        draft.closeMouths();
        for (Enclosure enclosure : fit.enclosures()) {
            enclosure.wall().clearObjects();
        }
        WallCorner before = outer.wall().outside(outer.gate());
        draft.knownAt(before.x(), draft.ground(before.x(), before.z()), before.z());
        return draft.finish();
    }

    /** The same compound at the next place that will do; null when that is too steep as well. */
    private LayoutPlan moved() {
        steep.add(fit.outline());
        return moves == MOVES ? context.refuse(LayoutRefusal.TOO_STEEP) : new CompoundPlanner(settings, context, steep, moves + 1).plan();
    }

    /** The first size everything fits into, or else the one that leaves out the fewest buildings. */
    private CompoundFit arranged(CompoundContents contents) {
        int limit = context.radius() - WallPlanner.reachOutside(settings.getWall(), context.pieces()) - 2;
        CompoundGrounds grounds = new CompoundGrounds(settings, context, limit, steep);
        double wardArea = settings.getWard() == null ? 0 : walled(contents.wardArea(settings.getSpacing()), settings.getWard().getWall(), 0);
        double inside = contents.area(settings);
        if (wardArea > 0) {
            inside += walled(wardArea, settings.getWall(), 2 * WallPlanner.reachOutside(settings.getWard().getWall(), context.pieces()) + 6);
        }
        double area = walled(inside, settings.getWall(), 0);
        CompoundFit best = null;
        for (int attempt = 0; attempt < TRIES && Math.sqrt(area) / 2 <= limit; attempt++) {
            CompoundFit tried = new CompoundFit(settings, context, contents, grounds, draft);
            if (tried.arrange(area, wardArea, best == null ? Integer.MAX_VALUE : best.missing())) {
                best = tried;
            }
            if (best != null && best.missing() == 0) {
                break;
            }
            area *= GROWTH;
            wardArea *= Math.sqrt(GROWTH);
        }
        return best;
    }

    /** The columns within the line of a wall that leaves {@code area} of them free inside it. */
    private static double walled(double area, IrisLayoutWall wall, int around) {
        double side = Math.sqrt(area) + wall.getThickness() + around + (wall.getTowers().getShape() == WallTowerShape.NONE ? 0 : CORNER_ROOM / 2D);
        return side * side;
    }

    /** Fixes the ground under every building, in the gates and under the cloister, and lets the rest of the yard meet it. */
    private void level() {
        Cloister cloister = fit.cloister();
        List<LayoutBounds> joined = new ArrayList<>();
        if (cloister != null) {
            joined.add(cloister.bounds());
        }
        for (Stand stand : fit.stands()) {
            if (cloister != null && stand.plot().intersects(cloister.bounds(), 1)) {
                joined.add(stand.plot());
            } else if (fit.isEntered(stand)) {
                ground.fix(ground.level(stand.plot()), List.of(stand.plot(), between(stand.columnX(1, -1), stand.columnZ(1, -1), stand.columnX(1, 1), stand.columnZ(1, 1))));
            } else {
                ground.fix(ground.level(stand.plot()), List.of(stand.plot()));
            }
        }
        if (cloister != null) {
            ground.fix(ground.level(cloister.bounds()), joined);
        }
        for (Enclosure enclosure : fit.enclosures()) {
            WallGate gate = enclosure.gate();
            boolean isOuter = enclosure == fit.enclosures().getFirst();
            ground.fix(isOuter ? terrain.ground(gate.x(), gate.z()) : ground.at(gate.x(), gate.z()), List.of(way(enclosure, isOuter)));
        }
        ground.settle(way(fit.enclosures().getFirst(), true));
    }

    /** The columns of the way through a gate and beside it that lie in the yard. */
    private static LayoutBounds way(Enclosure enclosure, boolean isOuter) {
        WallGate gate = enclosure.gate();
        WallCorner inside = enclosure.wall().inside(gate);
        WallCorner outside = enclosure.wall().outside(gate);
        int first = GateDrawing.first(enclosure.settings()) - GateDrawing.JAMB;
        int last = GateDrawing.last(enclosure.settings()) + GateDrawing.JAMB;
        int behind = gate.ahead(inside.x(), inside.z());
        int ahead = isOuter ? 0 : gate.ahead(outside.x(), outside.z());
        return between(gate.columnX(behind, first), gate.columnZ(behind, first), gate.columnX(ahead, last), gate.columnZ(ahead, last));
    }

    private static LayoutBounds between(int x, int z, int otherX, int otherZ) {
        return new LayoutBounds(Math.min(x, otherX), Math.min(z, otherZ), Math.max(x, otherX), Math.max(z, otherZ));
    }

    private void shapeYard() {
        LayoutBounds area = yard.area();
        LayoutBounds garden = fit.cloister() == null ? null
                : new LayoutBounds(fit.cloister().x(), fit.cloister().z(), fit.cloister().x(), fit.cloister().z()).grown(fit.cloister().garden());
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                Use use = yard.use(x, z);
                if (use == Use.OUTSIDE || use == Use.WET) {
                    continue;
                }
                boolean open = use == Use.OPEN;
                GroundSurface surface = garden != null && garden.contains(x, z) ? GroundSurface.NATURAL
                        : open && isPaved(x, z) ? GroundSurface.paved(settings.getFloor()) : open ? GroundSurface.NATURAL : GroundSurface.BARE;
                boolean overgrown = noise.patch(x + 311, z, WEAR_PATCH + 2) < decay - OVERGROWN;
                draft.shape(x, z, new GroundColumn(ground.at(x, z), Kind.GROUND, surface, overgrown ? 0 : settings.getClearance()));
            }
        }
    }

    /** Paving lies thick in the courtyard and along the ways and thins out from there. */
    private boolean isPaved(int x, int z) {
        if (settings.getFloor() == null) {
            return false;
        }
        double fromCourt = Math.max(Math.abs(x - fit.court().x()), Math.abs(z - fit.court().z())) - fit.courtReach();
        double away = Math.max(0, fromCourt);
        for (int besideX = -PAVED_EDGE; besideX <= PAVED_EDGE && away > 2; besideX++) {
            for (int besideZ = -PAVED_EDGE; besideZ <= PAVED_EDGE; besideZ++) {
                if (yard.isWay(x + besideX, z + besideZ)) {
                    away = Math.min(away, 2 + Distance.of(besideX, besideZ));
                }
            }
        }
        return noise.patch(x, z, WEAR_PATCH) > Math.max(away / PAVED_EDGE - 0.15D, decay * FLOOR_WEAR);
    }

    private void place(Stand stand, int level, long seed) {
        PieceSize size = stand.option().size();
        for (int x = stand.plot().minX(); x <= stand.plot().maxX(); x++) {
            for (int z = stand.plot().minZ(); z <= stand.plot().maxZ(); z++) {
                draft.shape(x, z, new GroundColumn(level, Kind.GROUND, GroundSurface.BARE, Math.max(settings.getClearance(), size.height())));
            }
        }
        PlannedPiece piece = draft.place(stand.option().key(), size, stand.x(), level + 1 - stand.option().entry().getSink(), stand.z(), stand.front(),
                IrisLayoutField.apply(stand.option().entry().getDistrict(), context.style(), context.data(), context.x(), context.z()), seed);
        IrisMaterialPalette path = settings.getPath();
        if (path != null && fit.isEntered(stand)) {
            GroundSurface surface = GroundSurface.paved(path);
            draft.approach(piece, stand.columnX(2, 0), stand.columnZ(2, 0), Math.min(3, settings.getPathWidth()), surface, surface, settings.getClearance());
        }
    }

    private void pave() {
        LayoutBounds area = yard.area();
        GroundSurface surface = settings.getPath() == null ? null : GroundSurface.paved(settings.getPath());
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (yard.isWay(x, z) && !draft.isOccupied(x, z)) {
                    draft.pave(x, z, isWornOff(x, z) ? null : surface);
                }
            }
        }
    }

    private void drawCloister() {
        Cloister cloister = fit.cloister();
        if (cloister == null) {
            return;
        }
        WallDrawing drawing = new WallDrawing(context, draft, settings.getWall());
        new CloisterDrawing(drawing, cloister, settings.getCloister(), ground.at(cloister.x(), cloister.z())).draw();
        IrisMaterialPalette floor = settings.getCloister().getFloor() == null ? drawing.materials.floor().blocks() : settings.getCloister().getFloor();
        LayoutBounds bounds = cloister.bounds();
        LayoutBounds garden = new LayoutBounds(cloister.x(), cloister.z(), cloister.x(), cloister.z()).grown(cloister.garden());
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                if (!garden.contains(x, z)) {
                    draft.pave(x, z, noise.patch(x, z, WEAR_PATCH) < decay * FLOOR_WEAR ? null : GroundSurface.paved(floor));
                }
            }
        }
        if (decay > 0) {
            LayoutNoise wear = new LayoutNoise(context.seed() + WEAR_SALT + 1);
            new WallRuin(drawing, wear, decay, (x, z, highest) -> CloisterDrawing.left(x, z, highest, draft.ground(x, z), wear, decay)).wear((x, z) -> yard.isWay(x, z) || bounds.contains(x, z));
        }
        drawing.masonry.raise(draft, decay);
    }

    /** Leads the paths of the yard through a gate, from the level ground behind it to that before it. */
    private void paveGate(Enclosure enclosure) {
        if (settings.getPath() == null) {
            return;
        }
        GroundSurface surface = GroundSurface.paved(settings.getPath());
        WallGate gate = enclosure.gate();
        WallCorner inside = enclosure.wall().inside(gate);
        WallCorner outside = enclosure.wall().outside(gate);
        for (int ahead = gate.ahead(inside.x(), inside.z()); ahead <= gate.ahead(outside.x(), outside.z()); ahead++) {
            for (int sideways = GateDrawing.first(enclosure.settings()); sideways <= GateDrawing.last(enclosure.settings()); sideways++) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                if (draft.column(x, z) != null || !terrain.isWater(x, z)) {
                    draft.pave(x, z, isWornOff(x, z) ? null : surface);
                }
            }
        }
    }

    private boolean isWornOff(int x, int z) {
        return noise.patch(x, z, WEAR_PATCH) < decay * FLOOR_WEAR;
    }

    /** Leads a road away from the gate, level until it is over the moat and from there the easiest way, and lets it end in the grass. */
    private void layRoad(Enclosure outer) {
        IrisMaterialPalette path = settings.getPath();
        if (path == null || settings.getRoad() < 1) {
            return;
        }
        WallGate gate = outer.gate();
        WallCorner start = outer.wall().outside(gate);
        int length = settings.getRoad();
        CompoundGrounds grounds = new CompoundGrounds(settings, context, context.radius(), steep);
        double aside = grounds.easiestWay(start, gate, length, noise);
        int straight = Math.min(ROAD_STRAIGHT, length);
        int bendX = start.x() + gate.out().stepX() * straight;
        int bendZ = start.z() + gate.out().stepZ() * straight;
        int sideways = (int) Math.round(aside * (length - straight));
        int endX = start.x() + gate.out().stepX() * length + gate.out().turned(1).stepX() * sideways;
        int endZ = start.z() + gate.out().stepZ() * length + gate.out().turned(1).stepZ() * sideways;
        GroundSurface surface = GroundSurface.paved(path);
        int first = GateDrawing.first(outer.settings());
        int last = GateDrawing.last(outer.settings());
        int width = Math.max(settings.getPathWidth(), last - first + 1);
        int ahead = gate.ahead(start.x(), start.z());
        draft.pad(between(gate.columnX(1, first), gate.columnZ(1, first), gate.columnX(ahead, last), gate.columnZ(ahead, last)),
                draft.ground(gate.x(), gate.z()), surface, settings.getClearance());
        draft.path(start.x(), start.z(), bendX, bendZ, width, surface, surface, settings.getClearance());
        draft.path(bendX, bendZ, endX, endZ, width, surface, surface, settings.getClearance());
        LayoutBounds around = new LayoutBounds(Math.min(start.x(), endX), Math.min(start.z(), endZ), Math.max(start.x(), endX), Math.max(start.z(), endZ))
                .grown(width);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                GroundColumn column = draft.column(x, z);
                double along = (double) gate.ahead(x, z) - gate.ahead(start.x(), start.z());
                if (column == null || column.kind() != Kind.GROUND || !draft.isWay(x, z) || along < 0 || outer.wall().isBehind(x, z)) {
                    continue;
                }
                double faded = Math.max((along / length - ROAD_WHOLE) / (1 - ROAD_WHOLE), decay * FLOOR_WEAR);
                if (noise.grain(x, z) * 0.6D + noise.smooth(x, z, 3) * 0.4D < faded) {
                    draft.shape(x, z, column.withSurface(GroundSurface.NATURAL));
                }
            }
        }
    }
}
