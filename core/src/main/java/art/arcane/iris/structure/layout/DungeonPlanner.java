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
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Plans one site of an {@link IrisDungeonLayout}: digs it a few times, keeps the best, and decides what goes into it. */
final class DungeonPlanner {
    private static final int ATTEMPTS = 12;
    private static final long DIG_SALT = 307L;
    private static final long DIG_STRIDE = 7_919L;
    private static final long CONTENT_SALT = 401L;
    private static final long FINISH_SALT = 503L;
    private static final long DRAW_SALT = 601L;
    private static final long CAP_SALT = 701L;
    private static final double DEAD_ENDS = 0.4D;
    /** Trees are cleared this high over the way in. */
    private static final int HEADROOM = 4;
    private static final int CAVE_WALL = 1;

    private final DungeonSetting set;
    private final LayoutContext context;

    DungeonPlanner(IrisDungeonLayout settings, LayoutContext context) {
        this.set = new DungeonSetting(settings, context);
        this.context = context;
    }

    LayoutPlan plan() {
        DungeonDig best = null;
        for (int attempt = 0; attempt < ATTEMPTS && (best == null || best.map().rooms().size() < set.count); attempt++) {
            DungeonDig dig = DungeonDig.dig(set, attempt, context.seed() + DIG_SALT + attempt * DIG_STRIDE);
            if (dig != null && (best == null || dig.map().rooms().size() > best.map().rooms().size())) {
                best = dig;
            }
        }
        if (best == null || best.map().rooms().size() * 2 < set.count) {
            return null;
        }
        DungeonMap map = best.map();
        best.deadEnds((int) Math.round(set.decay * DEAD_ENDS * map.rooms().size()));
        best.cap(context.seed() + CAP_SALT);
        finish(map);
        List<CaveWorks.Mouth> mouths = mouths(map);
        mouths.forEach(mouth -> map.rooms().getFirst().mayOpen(mouth.ahead(), set.spread));
        for (DungeonRoom room : map.rooms()) {
            if (room.isBuilt()) {
                room.plan(set);
            }
        }
        new DungeonFurnisher(set, map, context.seed() + CONTENT_SALT).furnish();
        return draft(best, mouths);
    }

    /** Hangs doors, lays rails and lets corridors fall in that are not the only way anywhere. */
    private void finish(DungeonMap map) {
        RNG rng = DungeonSetting.random(context.seed() + FINISH_SALT);
        for (DungeonLink link : map.links()) {
            IrisDungeonCorridor corridor = link.corridor().design();
            if (corridor.getDoors() > 0) {
                link.doors(takesDoor(link.from()) && rng.nextDouble() < corridor.getDoors(), takesDoor(link.to()) && rng.nextDouble() < corridor.getDoors());
            }
            if (corridor.getRails() > 0 && link.isFlat()) {
                link.railed(rng.nextDouble() < corridor.getRails() && link.corridor().wander() == 0 && !link.corridor().isCanal());
            }
            if (set.decay > 0 && link.kind() == Kind.LOOP && rng.nextDouble() < set.decay && link.chasm() == null) {
                link.collapse();
            }
        }
    }

    private static boolean takesDoor(DungeonRoom room) {
        return room != null && room.isBuilt() && !room.isRough() && !room.isSecret();
    }

    private LayoutPlan draft(DungeonDig dig, List<CaveWorks.Mouth> mouths) {
        DungeonMap map = dig.map();
        LayoutDraft draft = new LayoutDraft(context);
        RNG rng = DungeonSetting.random(context.seed() + DRAW_SALT);
        DungeonLink entrance = map.entrance();
        if (entrance != null) {
            open(draft, dig, entrance, rng);
        }
        for (DungeonRoom room : map.rooms()) {
            if (room.object() != null) {
                FittedPiece fitted = room.fitted();
                draft.place(room.object().key(), room.object().size(), room.originX(), fitted == null ? room.floor() + 1 - room.object().entry().getSink() : fitted.y(), room.originZ(),
                        fitted == null ? room.ahead().opposite() : fitted.front(), context.style(), rng.nextLong());
            }
        }
        List<FittedPiece> between = new ArrayList<>(map.passages());
        between.addAll(map.caps());
        for (FittedPiece piece : between) {
            draft.place(piece.option().key(), piece.option().size(), piece.x(), piece.y(), piece.z(), piece.front(), context.style(), rng.nextLong());
        }
        LayoutBox space = space(map);
        draft.draw(new DungeonDrawing(set, map, dig.surface(), dig.top() != null, mouths, context.seed() + DRAW_SALT), space.columns(),
                context.x(), 0, context.z(), space.minY(), space.maxY(), context.style(), rng.nextLong());
        map.rooms().stream().filter(DungeonRoom::isEnd).findFirst().ifPresent(end -> draft.leadsTo(end.box().columns(), end.floor() + 1));
        for (DungeonMap.Standing object : map.standing()) {
            draft.place(object.option().key(), object.option().size(), object.x(), object.y(), object.z(), object.front(), context.style(), rng.nextLong());
        }
        return draft.finish();
    }

    /** Levels the ground around the way in and puts its object over it. */
    private void open(LayoutDraft draft, DungeonDig dig, DungeonLink entrance, RNG rng) {
        Step first = entrance.steps().getFirst();
        LayoutBounds opening = entrance.opening();
        draft.pad(opening.grown(2), dig.surface(), GroundSurface.NATURAL, HEADROOM);
        draft.pad(opening.grown(1), dig.surface(), GroundSurface.BARE, HEADROOM);
        PieceDraw.Option top = dig.top();
        if (top != null) {
            PieceSize size = top.size();
            BlockFace front = first.ahead().opposite();
            LayoutBounds plot = size.footprint(first.x(), first.z(), front);
            draft.pad(plot.grown(1), dig.surface(), GroundSurface.NATURAL, HEADROOM);
            draft.pad(plot, dig.surface(), GroundSurface.BARE, HEADROOM);
            draft.place(top.key(), size, first.x(), dig.surface() + 1 - top.entry().getSink(), first.z(), front, context.style(), rng.nextLong());
        }
        draft.soften(LayoutDraft.SOFTEN_REACH);
        draft.knownAt(first.x(), dig.surface(), first.z());
    }

    private LayoutBox space(DungeonMap map) {
        List<LayoutBox> boxes = new ArrayList<>();
        map.rooms().forEach(room -> boxes.add(room.box()));
        map.links().forEach(link -> boxes.addAll(link.boxes()));
        map.caps().forEach(cap -> boxes.add(cap.box()));
        LayoutBounds columns = boxes.getFirst().columns();
        for (LayoutBox box : boxes) {
            columns = columns.union(box.columns());
        }
        if (set.decay > 0) {
            LayoutBounds reach = context.reach();
            columns = new LayoutBounds(Math.max(reach.minX(), columns.minX() - 1), Math.max(reach.minZ(), columns.minZ() - 1),
                    Math.min(reach.maxX(), columns.maxX() + 1), Math.min(reach.maxZ(), columns.maxZ() + 1));
        }
        return new LayoutBox(columns, boxes.stream().mapToInt(LayoutBox::minY).min().orElseThrow(), boxes.stream().mapToInt(LayoutBox::maxY).max().orElseThrow());
    }

    /** Where a dungeon without a way in may open into a cave: straight out of the first room, as far as nothing is in the way. */
    private List<CaveWorks.Mouth> mouths(DungeonMap map) {
        int reach = Math.clamp(set.layout.getEntrance().getCaveReach(), PackLimits.MIN_DUNGEON_CAVE_REACH, PackLimits.MAX_DUNGEON_CAVE_REACH);
        if (set.layout.getEntrance().getWay() != DungeonWay.NONE || reach == 0) {
            return List.of();
        }
        DungeonRoom start = map.rooms().getFirst();
        List<CaveWorks.Mouth> mouths = new ArrayList<>();
        for (RoomDoor exit : start.exits()) {
            if (start.doors().containsKey(exit)) {
                continue;
            }
            BlockFace side = exit.side();
            PieceDoor door = exit.listed();
            Spread spread = door == null || door.width() > set.spread.width() ? set.spread : Spread.of(door.width(), false);
            int x = start.doorX(exit, spread);
            int z = start.doorZ(exit, spread);
            int floor = start.floor(exit);
            int length = 0;
            while (length < reach) {
                LayoutBounds row = set.spread.around(x + side.stepX() * (length + 1), z + side.stepZ() * (length + 1)).grown(1);
                if (!map.isFree(new LayoutBox(row, floor - 5, floor + 9), 0, start)) {
                    break;
                }
                length++;
            }
            int lowest = Math.max(context.terrain().minY() + 2, context.terrain().lavaSurface() == LayoutTerrain.DRY ? Integer.MIN_VALUE : context.terrain().lavaSurface() + 1);
            int wall = door != null ? door.recess(start.walls()) + 1 : start.isRough() ? 2 : CAVE_WALL;
            mouths.add(new CaveWorks.Mouth(x, z, floor, side, wall, spread.width(), length, lowest));
        }
        return mouths;
    }
}
