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
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.FurnishedRoom;
import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;

/** Builds the corridors, stairs and shafts of a dungeon. */
final class CorridorMason {
    private static final int ROUGHNESS = 3;
    private static final double ROUGH_WALL = 0.5D;
    private static final double ROUGH_CEILING = 0.62D;
    private static final double PATHS = 0.45D;
    private static final int LIGHT_SPACING = 8;
    private static final double DARK = 0.6D;
    private static final double MISSING_RAILS = 0.5D;
    private static final double COBWEBS = 0.18D;
    private static final double FALLS = 0.4D;
    private static final int FALL_PATCH = 4;
    private static final double HEAP_SLOPE = 1.2D;
    private static final int RING_STEP = 5;
    private static final int VAULT_HEADROOM = 4;
    /** Furniture is taken away this high over the way in. */
    private static final int OPENING_HEADROOM = 2;
    private static final long SHAPE_SALT = 41L;
    private static final long PATH_SALT = 43L;
    private static final long LIGHT_SALT = 45L;
    private static final long RAIL_SALT = 47L;
    private static final long WEB_SALT = 49L;
    private static final long FALL_SALT = 51L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final Burrow burrow;
    private final ChasmMason chasms;
    private final double decay;

    CorridorMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.burrow = new Burrow(mason);
        this.chasms = new ChasmMason(mason);
        this.decay = mason.set.decay;
    }

    void hollow(DungeonLink link) {
        List<Step> steps = link.steps();
        boolean tunnel = link.corridor().isTunnel();
        for (int index = 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            boolean atShaft = link.isShaft() && index <= link.spread().high() + 1;
            if (link.isInCleft(index)) {
                continue;
            }
            if (link.corridor().isBurrow() && !atShaft && !(link.kind() == Kind.ENTRANCE && index <= link.height() + 2)) {
                burrow.hollow(link, index);
                continue;
            }
            forEach(link.columns(index), (x, z) -> {
                for (int y = step.floor() + 1; y <= step.floor() + link.height(); y++) {
                    mason.open(x, y, z, !tunnel);
                }
            });
            if (tunnel && !step.stair() && !link.isCorner(index) && !atShaft) {
                roughen(link, index);
            }
            LayoutBounds channel = link.channel(index);
            if (channel != null) {
                forEach(channel, (x, z) -> {
                    for (int y = step.floor(); y > step.floor() - link.corridor().below(); y--) {
                        mason.flood(x, y, z, true);
                    }
                });
            }
        }
        if (link.corridor().isBurrow()) {
            burrow.tidy(link);
        }
        if (link.chasm() != null) {
            chasms.hollow(link);
        }
        if (link.isShaft()) {
            Step foot = steps.getFirst();
            forEach(link.spread().around(foot.x(), foot.z()), (x, z) -> {
                for (int y = foot.floor() + 1; y <= link.shaftTop(); y++) {
                    mason.open(x, y, z, !tunnel);
                }
            });
        }
    }

    private void roughen(DungeonLink link, int index) {
        Step step = link.steps().get(index);
        boolean frame = isFrame(link, index);
        LayoutBounds row = link.columns(index);
        LayoutBounds wide = widened(row, step.ahead());
        forEach(wide, (x, z) -> {
            if (row.contains(x, z)) {
                if (mason.patches(x, step.floor() + link.height(), z, ROUGHNESS, SHAPE_SALT) > ROUGH_CEILING) {
                    mason.open(x, step.floor() + link.height() + 1, z, false);
                }
                return;
            }
            for (int y = step.floor() + 1; y <= step.floor() + link.height(); y++) {
                if (frame || y < step.floor() + link.height() && mason.patches(x, y, z, ROUGHNESS, SHAPE_SALT) > ROUGH_WALL) {
                    mason.open(x, y, z, false);
                }
            }
        });
    }

    /** The row with one more column at each end. */
    private static LayoutBounds widened(LayoutBounds row, BlockFace ahead) {
        return ahead.stepX() == 0 ? new LayoutBounds(row.minX() - 1, row.minZ(), row.maxX() + 1, row.maxZ())
                : new LayoutBounds(row.minX(), row.minZ() - 1, row.maxX(), row.maxZ() + 1);
    }

    /** Whether a rib or a timber frame stands here: at even distances along every straight, level stretch. */
    private boolean isFrame(DungeonLink link, int index) {
        int supports = link.corridor().isBurrow() ? 0 : link.corridor().design().getSupports();
        List<Step> steps = link.steps();
        if (supports <= 0 || steps.get(index).stair()) {
            return false;
        }
        int first = index;
        while (first > 0 && continues(steps, first - 1)) {
            first--;
        }
        int last = index;
        while (last < steps.size() - 1 && continues(steps, last)) {
            last++;
        }
        int margin = link.spread().high() + 1;
        int from = first + (first == 0 ? link.isShaft() ? margin + 1 : 1 : margin);
        int to = last - (last == steps.size() - 1 ? 1 : margin);
        int room = to - from;
        return room >= 0 && index >= from && index <= to && (index - from - (room % supports) / 2) % supports == 0 && index - from >= (room % supports) / 2;
    }

    /** Whether the step after this one goes straight on at the same height. */
    private static boolean continues(List<Step> steps, int index) {
        Step step = steps.get(index);
        Step next = steps.get(index + 1);
        return step.ahead() == next.ahead() && !step.stair() && !next.stair();
    }

    void finish(DungeonLink link, RNG rng) {
        List<Step> steps = link.steps();
        boolean tunnel = link.corridor().isTunnel();
        for (int index = 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            LayoutBounds columns = link.columns(index);
            if (link.isInCleft(index)) {
                continue;
            }
            if (step.stair()) {
                forEach(columns, (x, z) -> mason.put(x, step.floor(), z, materials.steps(step.ahead().opposite())));
            }
            if (tunnel || link.corridor().isBurrow()) {
                tread(link, index, columns);
            } else if (!step.stair() || link.height() >= VAULT_HEADROOM) {
                forEach(columns, (x, z) -> {
                    int y = step.floor() + link.height();
                    if (y < mason.surface && link.spread().width() > 1) {
                        mason.cornice(x, y, z, (nearX, nearY, nearZ) -> !mason.isOpen(nearX, nearY, nearZ));
                    }
                });
            }
            if (isFrame(link, index)) {
                if (tunnel) {
                    timber(link, index);
                } else {
                    rib(link, index);
                }
            }
        }
        if (!tunnel) {
            lights(link);
        }
        if (link.corridor().isCanal()) {
            channel(link);
        }
        if (link.chasm() != null) {
            chasms.finish(link);
        }
        if (link.isRailed()) {
            rails(link);
        }
        if (link.isShaft()) {
            shaft(link);
        }
        if (link.kind() == Kind.ENTRANCE) {
            if (mason.topped) {
                forEach(link.opening(), (x, z) -> mason.empty(x, mason.surface + 1, z, OPENING_HEADROOM));
            } else {
                parapet(link);
            }
        }
        if (link.isCollapsed()) {
            collapse(link);
        } else if (link.isFlat() && !link.isShaft()) {
            furnish(link, rng);
        }
    }

    private void tread(DungeonLink link, int index, LayoutBounds columns) {
        Step step = link.steps().get(index);
        if (step.stair()) {
            return;
        }
        forEach(columns, (x, z) -> {
            boolean trodden = link.corridor().isTunnel() || materials.isTrodden();
            if (trodden && (link.isRailed() && x == step.x() && z == step.z() || mason.patches(x, 0, z, ROUGHNESS, PATH_SALT) < PATHS)) {
                mason.inlay(x, step.floor(), z, materials.path());
            }
            int top = step.floor() + link.height();
            boolean edge = !mason.isOpen(x + step.ahead().turned(1).stepX(), top, z + step.ahead().turned(1).stepZ())
                    || !mason.isOpen(x - step.ahead().turned(1).stepX(), top, z - step.ahead().turned(1).stepZ());
            if (edge && link.height() > 3 && link.spread().width() > 1 && mason.roll(x, top, z, WEB_SALT) < decay * COBWEBS) {
                mason.put(x, top, z, DungeonMaterials.cobweb());
            }
        });
    }

    /** Two posts let into the walls and a beam across, with a lamp under every other one. */
    private void timber(DungeonLink link, int index) {
        Step step = link.steps().get(index);
        LayoutBounds row = link.columns(index);
        int beam = step.floor() + (link.height() > 3 ? link.height() : link.height() + 1);
        BlockFace along = step.ahead().turned(1);
        forEach(widened(row, step.ahead()), (x, z) -> {
            if (!row.contains(x, z)) {
                for (int y = step.floor() + 1; y < beam; y++) {
                    mason.put(x, y, z, materials.post());
                }
            }
            mason.put(x, beam, z, materials.beam(along));
        });
        if (link.spread().width() > 2 && link.height() > 3 && mason.roll(step.x(), beam, step.z(), LIGHT_SALT) < lit()) {
            boolean far = index % 2 == 0;
            mason.put(far ? row.maxX() : row.minX(), beam - 1, far ? row.maxZ() : row.minZ(), DungeonMaterials.light(true));
        }
    }

    /** A band of trim round the corridor that arches over it. */
    private void rib(DungeonLink link, int index) {
        Step step = link.steps().get(index);
        LayoutBounds row = link.columns(index);
        BlockFace right = step.ahead().turned(1);
        int top = step.floor() + link.height();
        forEach(widened(row, step.ahead()), (x, z) -> {
            if (!row.contains(x, z)) {
                for (int y = step.floor() + 1; y <= top; y++) {
                    mason.inlay(x, y, z, materials.trim());
                }
                return;
            }
            mason.inlay(x, top + 1, z, materials.trim());
            boolean toRight = !row.contains(x + right.stepX(), z + right.stepZ());
            boolean toLeft = !row.contains(x - right.stepX(), z - right.stepZ());
            if (toRight != toLeft && link.height() >= VAULT_HEADROOM && link.spread().width() > 2) {
                mason.put(x, top, z, materials.trim());
                mason.put(x, top - 1, z, materials.cornice(toRight ? right : right.opposite(), "straight"));
            }
        });
    }

    private double lit() {
        return mason.set.layout.getLights() * (1 - DARK * decay);
    }

    private void lights(DungeonLink link) {
        List<Step> steps = link.steps();
        for (int index = LIGHT_SPACING / 2; index < steps.size() - 1; index += LIGHT_SPACING) {
            Step step = steps.get(index);
            int y = step.floor() + link.height();
            if (!step.stair() && !link.isInCleft(index) && link.height() >= VAULT_HEADROOM && !mason.isBuilt(step.x(), y, step.z()) && mason.roll(step.x(), y, step.z(), LIGHT_SALT) < lit()) {
                mason.put(step.x(), y, step.z(), DungeonMaterials.light(true));
            }
        }
    }

    private void rails(DungeonLink link) {
        List<Step> steps = link.steps();
        for (int index = link.isShaft() ? link.spread().high() + 1 : 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            if (mason.patches(step.x(), step.floor(), step.z(), ROUGHNESS, RAIL_SALT) >= decay * MISSING_RAILS) {
                BlockFace out = index + 1 < steps.size() ? steps.get(index + 1).ahead() : step.ahead();
                mason.put(step.x(), step.floor() + 1, step.z(), DungeonMaterials.rail(shape(step.ahead().opposite(), out)));
            }
        }
    }

    /** Fills the middle of a CANAL and lays its bridges. */
    private void channel(DungeonLink link) {
        String fluid = link.corridor().design().getFluid();
        BuildBlock block = DungeonMaterials.fluid(fluid == null ? DungeonMaterials.WATER : fluid);
        for (int index = 0; index < link.steps().size(); index++) {
            LayoutBounds channel = link.channel(index);
            if (channel == null) {
                continue;
            }
            int floor = link.steps().get(index).floor();
            boolean bridge = link.isBridge(index);
            forEach(link.columns(index), (x, z) -> {
                if (!channel.contains(x, z)) {
                    if (channel.grown(1).contains(x, z)) {
                        mason.inlay(x, floor, z, materials.border());
                    }
                    return;
                }
                for (int y = floor; y > floor - link.corridor().below(); y--) {
                    if (!mason.isBuilt(x, y, z)) {
                        mason.put(x, y, z, bridge && y == floor ? materials.border() : block);
                    }
                }
            });
        }
    }

    /** The rail that joins two sides, as the game names it. */
    private static String shape(BlockFace one, BlockFace other) {
        BlockFace first = one.stepZ() != 0 ? one : other;
        BlockFace second = one.stepZ() != 0 ? other : one;
        if (first.stepZ() == 0) {
            return "east_west";
        }
        return second.stepZ() != 0 ? "north_south" : first.key() + "_" + second.key();
    }

    private void shaft(DungeonLink link) {
        Step foot = link.steps().getFirst();
        LayoutBounds around = link.spread().around(foot.x(), foot.z());
        BlockFace back = foot.ahead().opposite();
        int x = back.stepX() == 0 ? foot.x() : back.stepX() > 0 ? around.maxX() : around.minX();
        int z = back.stepZ() == 0 ? foot.z() : back.stepZ() > 0 ? around.maxZ() : around.minZ();
        for (int y = foot.floor() + 1; y <= link.shaftTop(); y++) {
            mason.inlay(x + back.stepX(), y, z + back.stepZ(), materials.wall());
            mason.put(x, y, z, DungeonMaterials.ladder(foot.ahead()));
        }
        if (!link.corridor().isTunnel()) {
            return;
        }
        LayoutBounds ring = around.grown(1);
        for (int y = link.shaftTop() - 1; y > foot.floor() + link.height() + 1; y -= RING_STEP) {
            int height = y;
            forEach(ring, (ringX, ringZ) -> {
                boolean onX = ringX == ring.minX() || ringX == ring.maxX();
                boolean onZ = ringZ == ring.minZ() || ringZ == ring.maxZ();
                if (onX || onZ) {
                    mason.inlay(ringX, height, ringZ, materials.beam(onX && !onZ ? BlockFace.SOUTH : BlockFace.EAST));
                }
            });
        }
    }

    /** A low wall around an opening nothing stands over, except where one goes in. */
    private void parapet(DungeonLink link) {
        Step first = link.steps().getFirst();
        LayoutBounds hole = link.opening();
        LayoutBounds ring = hole.grown(1);
        BlockFace open = first.ahead().opposite();
        forEach(ring, (x, z) -> {
            boolean front = open.stepX() > 0 && x == ring.maxX() || open.stepX() < 0 && x == ring.minX() || open.stepZ() > 0 && z == ring.maxZ() || open.stepZ() < 0 && z == ring.minZ();
            if (hole.contains(x, z)) {
                return;
            }
            mason.put(x, mason.surface, z, materials.trim());
            if (!front && mason.roll(x, 0, z, FALL_SALT) >= decay * FALLS) {
                mason.put(x, mason.surface + 1, z, materials.wall());
            }
        });
    }

    /** Fills a corridor that fell in, from its middle or its lost end. */
    private void collapse(DungeonLink link) {
        List<Step> steps = link.steps();
        int middle = link.kind() == Kind.DEAD_END ? steps.size() - 1 : steps.size() / 2;
        for (int index = 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            int distance = Math.abs(index - middle);
            LayoutBounds channel = link.channel(index);
            forEach(link.columns(index), (x, z) -> {
                double heap = link.height() + 1.5D - distance * HEAP_SLOPE + 1.6D * (mason.patches(x, 0, z, 2, FALL_SALT) - 0.5D);
                for (int y = channel != null && channel.contains(x, z) ? 1 - link.corridor().below() : 1; heap >= 1 && y <= Math.min(link.height(), heap); y++) {
                    boolean top = y + 1 > heap && y < link.height();
                    mason.put(x, step.floor() + y, z, top ? materials.rubble(mason.roll(x, y, z, FALL_SALT), step.ahead()) : materials.heap());
                }
            });
        }
    }

    /** Furniture, and stones that came down along the walls. */
    private void furnish(DungeonLink link, RNG rng) {
        List<Step> steps = link.steps();
        List<RoomFurniture> furniture = mason.furniture(DungeonArea.CORRIDORS, link.zone());
        if (furniture.isEmpty() && decay <= 0) {
            return;
        }
        int floor = steps.getFirst().floor();
        LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
        LayoutBounds around = link.columns(0);
        for (int index = 0; index < steps.size(); index++) {
            LayoutBounds columns = link.columns(index);
            around = around.union(columns);
            LayoutBounds channel = link.isBridge(index) ? null : link.channel(index);
            forEach(columns, (x, z) -> {
                boolean open = !link.corridor().isBurrow() || mason.isOpen(x, floor + 1, z) && mason.isOpen(x, floor + 2, z);
                if (open && (channel == null || !channel.contains(x, z))) {
                    cells.add(GroundWorks.key(x, z));
                }
            });
        }
        FurnishedRoom furnished = new FurnishedRoom(around.minX(), around.minZ(), around.maxX(), around.maxZ(), floor, floor + link.height() + 1);
        forEach(around.grown(1), (x, z) -> {
            if (cells.contains(GroundWorks.key(x, z))) {
                furnished.floor(x, z);
            } else {
                furnished.wall(x, z);
            }
        });
        furnished.enclose();
        for (int index = 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            LayoutBounds channel = link.channel(index);
            if (index < 2 || index >= steps.size() - 2 || link.isInCleft(index)) {
                forEach(link.columns(index), (x, z) -> {
                    if (cells.contains(GroundWorks.key(x, z))) {
                        furnished.enterAt(x, z);
                    }
                });
            } else if (channel != null) {
                forEach(link.columns(index), (x, z) -> {
                    if (channel.grown(1).contains(x, z) && cells.contains(GroundWorks.key(x, z))) {
                        furnished.enterAt(x, z);
                    }
                });
            } else {
                Step before = steps.get(index - 1);
                if (before.ahead() == step.ahead()) {
                    furnished.enterAt(before.x() + step.ahead().stepX(), before.z() + step.ahead().stepZ());
                }
                furnished.enterAt(step.x(), step.z());
            }
        }
        if (link.corridor().isBurrow()) {
            furniture.removeIf(piece -> piece.at() == FurnitureSpot.CEILING);
        }
        furnished.furnish(mason.site(), furniture, link.zone(), rng);
        if (link.corridor().isBurrow()) {
            bumps(link, floor);
        }
        cells.forEach((long key) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            if (decay > 0 && !mason.isBuilt(x, floor + 1, z) && mason.patches(x, 1, z, FALL_PATCH, FALL_SALT) < decay * FALLS && furnished.claim(x, z)) {
                mason.put(x, floor + 1, z, materials.rubble(mason.roll(x, 1, z, FALL_SALT), steps.getFirst().ahead()));
            }
        });
    }

    /** Ground that slid down along the walls of a BURROW. */
    private void bumps(DungeonLink link, int floor) {
        LongOpenHashSet middle = new LongOpenHashSet();
        link.steps().forEach(step -> middle.add(GroundWorks.key(step.x(), step.z())));
        for (int index = 2; index < link.steps().size() - 2; index++) {
            int row = index;
            forEach(link.columns(index), (x, z) -> {
                if (!middle.contains(GroundWorks.key(x, z)) && mason.isOpen(x, floor + 1, z) && !mason.isBuilt(x, floor + 1, z) && burrow.isBump(link, row, x, z)) {
                    mason.put(x, floor + 1, z, materials.floorSlab());
                }
            });
        }
    }

    private static void forEach(LayoutBounds columns, Column visitor) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                visitor.at(x, z);
            }
        }
    }

    private interface Column {
        void at(int x, int z);
    }
}
