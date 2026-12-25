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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.object.IrisObject;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/** Plans dungeons, digs them into made-up land and checks what every one of them has to keep. */
final class DungeonSamples {
    static final int X = 100;
    static final int Z = -60;
    static final int RADIUS = 80;
    static final int COVER = 3;
    static final int HUT = 11;

    static final String LOOT = """
            {"at":"WALL","count":[[0,0],[1,4]],"blocks":[{"fixture":{"block":"minecraft:chest","loot":["chests/any"]}}]}""";
    static final String FURNITURE = """
            {"at":"CORNER","count":3,"blocks":[{"fixture":{"block":"minecraft:barrel"}}]},
            {"at":"WALL","row":[1,4],"count":[2,8],"blocks":[{"fixture":{"block":"minecraft:bookshelf"}},{"up":1,"fixture":{"block":"minecraft:bookshelf"}}]},
            {"at":"ROWS","count":4,"blocks":[{"form":"SLAB"},{"out":1,"form":"STAIRS"}]},{"at":"MIDDLE","blocks":[{"form":"FENCE"}]}""";
    static Gson gson;
    static IrisData data;
    static final SamplePieces PIECES = new SamplePieces().with("hut", HUT, HUT, 6).with("tomb", 2, 3, 2).with("cell", 9, 7, 6).with("shaft", 9, 7, 12);

    private DungeonSamples() {
    }

    /** A dungeon that was planned and dug, with the way it was asked for. */
    record Dug(String name, LayoutPlan plan, DungeonMap map, DungeonSetting set, DugWorld world, LayoutTerrain land) {
        /** Everywhere one gets to from the grass before the entrance. */
        Set<Spot> walked() {
            Step first = map.entrance().steps().getFirst();
            boolean topped = plan.pieces().getFirst().key().equals("hut");
            BlockFace out = topped ? plan.pieces().getFirst().front() : first.ahead().opposite();
            Spread spread = map.entrance().spread();
            int side = out.stepX() + out.stepZ() > 0 ? spread.high() : spread.low();
            int away = topped ? HUT / 2 + 1 : map.entrance().isShaft() ? 2 + side : 2;
            int surface = ((DungeonDrawing) plan.drawing()).surface();
            return world.walk(List.of(new Spot(first.x() + away * out.stepX(), 2 * surface + 2, first.z() + away * out.stepZ())));
        }
    }

    /** Readies a pack with a few objects; call it before anything else. */
    static void bind() {
        new GameLikeBlocks().bind();
        data = mock(IrisData.class, withSettings().stubOnly().defaultAnswer(CALLS_REAL_METHODS));
        doReturn(new File("no-such-pack")).when(data).getDataFolder();
        doReturn(mock(ResourceLoader.class)).when(data).getBlockLoader();
        doReturn(null).when(data).getEngine();
        doReturn(null).when(data).load(eq(IrisObject.class), any(String.class), anyBoolean());
        doReturn(shell(HUT, 6, HUT, true)).when(data).load(IrisObject.class, "hut", false);
        doReturn(shell(9, 6, 7, false)).when(data).load(IrisObject.class, "cell", false);
        doReturn(shell(2, 2, 3, false)).when(data).load(IrisObject.class, "tomb", false);
        gson = new GsonBuilder().registerTypeAdapterFactory(data).create();
        doReturn(gson).when(data).getGson();
    }

    /** Walls, a floor and a roof around nothing, with a door in the south if asked for. Its floor is the lowest layer. */
    static IrisObject shell(int width, int height, int depth, boolean door) {
        IrisObject object = new IrisObject(width, height, depth);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) {
                    boolean inside = x > 0 && x < width - 1 && y > 0 && y < height - 1 && z > 0 && z < depth - 1;
                    boolean opening = door && x == width / 2 && z == depth - 1 && y > 0 && y < 3;
                    if (!inside && !opening) {
                        object.getBlocks().put(new IrisBlockVector(x - width / 2, y - height / 2, z - depth / 2), B.getState("minecraft:cobblestone"));
                    }
                }
            }
        }
        return object;
    }

    /** A cap of plain wall, five wide and two thick: its doorway is saved walled up, and behind the wall is only a foot. */
    static IrisObject wall() {
        IrisObject wall = new IrisObject(5, 5, 3);
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 5; y++) {
                for (int z = y == 0 ? 0 : 1; z < 3; z++) {
                    wall.getBlocks().put(new IrisBlockVector(x - 2, y - 2, z - 1), B.getState("minecraft:cobblestone"));
                }
            }
        }
        return wall;
    }

    /** The cap stands as saved but for its doorway, and what it leaves free was not dug out. */
    static void assertAsSaved(String name, DugWorld world, FittedPiece cap, IrisObject saved) {
        PieceDoor doorway = cap.doors().getFirst();
        for (int x = 0; x < saved.getW(); x++) {
            for (int y = 0; y < saved.getH(); y++) {
                for (int z = 0; z < saved.getD(); z++) {
                    PieceDoor cell = PieceDoor.of(PieceDoorTest.door(DoorSide.SOUTH, x, y, z, 1, 1), cap.option().size()).turned(cap.front()).movedBy(cap.x(), cap.y(), cap.z());
                    String at = name + " " + cap.option().key() + " at " + x + "," + y + "," + z;
                    if (saved.getBlocks().get(new IrisBlockVector(x - saved.getW() / 2, y - saved.getH() / 2, z - saved.getD() / 2)) == null) {
                        assertFalse(at, world.isDug(cell.middleX(), cell.y(), cell.middleZ()));
                        continue;
                    }
                    boolean open = doorway.columns().contains(cell.middleX(), cell.middleZ()) && cell.y() >= doorway.y() && cell.y() < doorway.y() + doorway.height();
                    assertEquals(at, open, world.block(cell.middleX(), cell.y(), cell.middleZ()).isEmpty());
                }
            }
        }
    }

    static IrisDungeonLayout layout(String json) {
        IrisDungeonLayout layout = gson.fromJson(json, IrisDungeonLayout.class);
        for (IrisLayoutPiece piece : layout.pieces()) {
            if (List.of("hut", "cell").contains(piece.getPlace().getFirst())) {
                piece.setSink(1);
            }
        }
        return layout;
    }

    static LayoutContext context(LayoutTerrain land, long seed, double decay, int y) {
        return new LayoutContext(data, X, y, Z, RADIUS, seed, false, new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), land, PIECES);
    }

    /** Null when the dungeon did not fit. */
    static Dug dig(String name, String json, LayoutTerrain land, long seed, double decay) {
        return dig(name, json, land, (x, y, z) -> null, seed, decay);
    }

    static Dug dig(String name, String json, LayoutTerrain land, DugWorld.Caves caves, long seed, double decay) {
        IrisDungeonLayout layout = layout(json);
        LayoutContext context = context(land, seed, decay, land.ground(X, Z));
        LayoutPlan plan = layout.plan(context);
        return plan == null ? null : new Dug(name + " seed " + seed + " decay " + decay, plan, ((DungeonDrawing) plan.drawing()).map(),
                ((DungeonDrawing) plan.drawing()).set(), new DugWorld(land, caves).build(data, "test", plan), land);
    }

    /** What one does not get to: rooms of which most is out of reach, open corridors that are blocked, and chests nobody can open. */
    static List<String> cutOff(Dug dug) {
        List<String> failures = new ArrayList<>();
        Set<Spot> walked = dug.walked();
        for (DungeonLink link : dug.map.links()) {
            if (link.isCollapsed()) {
                continue;
            }
            for (int index = 0; index < link.steps().size(); index++) {
                Step step = link.steps().get(index);
                int height = 2 * step.floor() + 2;
                LayoutBounds way = link.channel(index) == null ? new LayoutBounds(step.x(), step.z(), step.x(), step.z()) : link.columns(index);
                if (columns(way).stream().noneMatch(column -> walked.contains(new Spot(column[0], height, column[1])))) {
                    failures.add(dug.name + ": " + link.corridor().style() + " " + link.kind() + " " + link.spread().width() + "x" + link.height() + (link.isShaft() ? " shaft" : "") + " blocked at " + step + " by " + dug.world.material(step.x(), step.floor() + 1, step.z())
                            + "/" + dug.world.material(step.x(), step.floor() + 2, step.z()));
                    break;
                }
            }
        }
        for (DungeonRoom room : dug.map.rooms()) {
            if (isWalledUp(dug, room)) {
                continue;
            }
            int floor = 0;
            int reached = 0;
            for (int x = room.walls().minX() + 1; x < room.walls().maxX(); x++) {
                for (int z = room.walls().minZ() + 1; z < room.walls().maxZ(); z++) {
                    for (int height = 2 * room.floor() + 2; height <= 2 * room.floor() + 4; height++) {
                        boolean inside = !room.isBuilt() || room.plan(dug.set).isOpen(x, z) && !isIsland(room.plan(dug.set).basin(), x, z);
                        if (inside && dug.world.isDug(x, room.floor() + 1, z) && dug.world.isStandable(x, height, z)) {
                            floor++;
                            reached += walked.contains(new Spot(x, height, z)) ? 1 : 0;
                        }
                    }
                }
            }
            if (reached == 0 || reached < 0.8 * floor) {
                failures.add(dug.name + ": " + reached + " of " + floor + " in the room at " + room.walls() + " y " + room.floor() + " " + (room.design() == null ? "object" : room.design().getShape() + " rough " + room.isRough()) + (room.isEnd() ? " end" : ""));
            }
        }
        dug.world.written.forEach((long at, String state) -> {
            if (state.startsWith("minecraft:chest") && dug.map.rooms().stream().noneMatch(room -> room.walls().contains(DugWorld.x(at), DugWorld.z(at)) && isWalledUp(dug, room))) {
                boolean beside = false;
                for (BlockFace side : DungeonFloor.SIDES) {
                    for (int height = 2 * DugWorld.y(at) - 1; height <= 2 * DugWorld.y(at) + 1; height++) {
                        beside |= walked.contains(new Spot(DugWorld.x(at) + side.stepX(), height, DugWorld.z(at) + side.stepZ()));
                    }
                }
                if (!beside) {
                    failures.add(dug.name + ": nobody gets to the chest at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at));
                }
            }
        });
        return failures;
    }

    /** The columns of the only door of a secret room, where the rubble shows it. */
    static LayoutBounds hiddenDoor(DungeonRoom room) {
        Map.Entry<RoomDoor, DungeonLink> door = room.doors().entrySet().iterator().next();
        return RoomMason.doorway(room, door.getKey().side(), door.getValue().spread(), 1);
    }

    /** The middle column of the rubble before a secret room. */
    static int[] patch(DungeonRoom room) {
        LayoutBounds door = hiddenDoor(room);
        return new int[]{Math.floorDiv(door.minX() + door.maxX(), 2), Math.floorDiv(door.minZ() + door.maxZ(), 2)};
    }

    /** Whether nobody has dug through to a secret room yet. */
    static boolean isWalledUp(Dug dug, DungeonRoom room) {
        return room.isSecret() && !dug.world.isDug(patch(room)[0], room.floor() + 1, patch(room)[1]);
    }

    /** Whether the column stands in a basin where nobody has to get to. */
    private static boolean isIsland(Basin basin, int x, int z) {
        return basin != null && basin.isIn(x, z) && basin.depth(x, z) == 0;
    }

    static List<int[]> columns(LayoutBounds bounds) {
        List<int[]> columns = new ArrayList<>();
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                columns.add(new int[]{x, z});
            }
        }
        return columns;
    }

    /** Fails where something lies outside of what the plan said, or too close under the surface. */
    static void assertInReach(Dug dug) {
        LayoutBounds reach = new LayoutBounds(X - RADIUS, Z - RADIUS, X + RADIUS, Z + RADIUS);
        for (long at : dug.world.written.keySet()) {
            assertTrue(dug.name + " wrote " + DugWorld.x(at) + "," + DugWorld.z(at) + " outside of " + dug.plan.bounds(), dug.plan.bounds().contains(DugWorld.x(at), DugWorld.z(at)));
            assertTrue(dug.name + " wrote at y " + DugWorld.y(at), reach.contains(DugWorld.x(at), DugWorld.z(at)) && DugWorld.y(at) >= dug.plan.minY() && DugWorld.y(at) <= dug.plan.maxY());
        }
        for (DungeonRoom room : dug.map.rooms()) {
            assertCovered(dug, room.box().columns(), room.box().maxY());
        }
        for (DungeonLink link : dug.map.links()) {
            if (link.chasm() != null) {
                assertCovered(dug, link.chasm().box().columns(), link.chasm().box().maxY());
            }
            for (Step step : link.kind() == Kind.ENTRANCE ? List.<Step>of() : link.steps()) {
                assertCovered(dug, link.spread().across(step.x(), step.z(), step.ahead()), step.floor() + link.height() + 1);
            }
        }
    }

    static void assertCovered(Dug dug, LayoutBounds columns, int ceiling) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                int rock = dug.land.ground(x, z) - ceiling;
                assertTrue(dug.name + " " + rock + " blocks over " + columns + " at " + x + "," + ceiling + "," + z, rock >= COVER);
            }
        }
    }

    /** Walls have openings where a corridor of the room meets them, and nowhere else. */
    static void assertOpensOnlyAtDoors(Dug dug, DungeonRoom room) {
        if (!room.isBuilt() || room.isRough()) {
            return;
        }
        LayoutBounds walls = room.walls();
        for (int x = walls.minX(); x <= walls.maxX(); x++) {
            for (int z = walls.minZ(); z <= walls.maxZ(); z++) {
                if (walls.grown(-1).contains(x, z)) {
                    continue;
                }
                int column = x;
                int row = z;
                boolean door = !room.isSecret() && room.doors().entrySet().stream().anyMatch(entry -> RoomMason.doorway(room, entry.getKey().side(), entry.getValue().spread(), 1).contains(column, row));
                for (int y = room.floor() + 1; y <= room.floor() + room.height(); y++) {
                    assertTrue(dug.name() + " " + room.box() + " is open at " + x + "," + y + "," + z, door || !dug.world().isDug(x, y, z));
                }
            }
        }
    }

    /** Fluids that would run into open space beside or under them. */
    static List<String> leaks(Dug dug) {
        List<String> leaks = new ArrayList<>();
        dug.world.written.forEach((long at, String state) -> {
            if (!isFluid(state)) {
                return;
            }
            for (int[] step : Excavation.AROUND) {
                int x = DugWorld.x(at) + step[0];
                int y = DugWorld.y(at) + step[1];
                int z = DugWorld.z(at) + step[2];
                if (step[1] <= 0 && dug.world.block(x, y, z).isEmpty()) {
                    leaks.add(dug.name + ": " + state + " at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at) + " runs into " + x + "," + y + "," + z);
                }
            }
        });
        return leaks;
    }

    static boolean isFluid(String state) {
        return state.startsWith("minecraft:water") || state.startsWith("minecraft:lava");
    }

    private static String corridorAt(Dug dug, int x, int y, int z) {
        return dug.map.links().stream().filter(link -> link.boxes().stream().anyMatch(box -> box.columns().grown(1).contains(x, z) && box.minY() - 1 <= y && box.maxY() + 1 >= y))
                .map(link -> link.corridor().style() + " " + link.kind() + " " + link.spread().width() + "x" + link.height() + (link.chasm() == null ? "" : " over " + link.chasm().box())).toList().toString();
    }

    private static String where(Dug dug, long at) {
        return dug.map.rooms().stream().filter(room -> room.box().columns().contains(DugWorld.x(at), DugWorld.z(at)) && room.box().minY() <= DugWorld.y(at) && room.box().maxY() >= DugWorld.y(at))
                .map(room -> room.isBuilt() ? room.design().getShape() + " " + room.design().getCeiling() + " rough " + room.isRough() + " floor " + room.floor() + " height " + room.height() : "object").findFirst().orElseGet(() -> corridorAt(dug, DugWorld.x(at), DugWorld.y(at), DugWorld.z(at)));
    }

    /** Blocks nothing holds: no chain of blocks leads from them to the rock. */
    static List<String> floating(Dug dug) {
        LongOpenHashSet held = new LongOpenHashSet();
        ArrayDeque<Long> next = new ArrayDeque<>();
        dug.world.written.forEach((long at, String state) -> {
            for (int[] step : Excavation.AROUND) {
                int x = DugWorld.x(at) + step[0];
                int y = DugWorld.y(at) + step[1];
                int z = DugWorld.z(at) + step[2];
                if (!state.isEmpty() && !dug.world.written.containsKey(DugWorld.key(x, y, z)) && !dug.world.block(x, y, z).isEmpty() && held.add(at)) {
                    next.add(at);
                }
            }
        });
        while (!next.isEmpty()) {
            long at = next.poll();
            for (int[] step : Excavation.AROUND) {
                long beside = DugWorld.key(DugWorld.x(at) + step[0], DugWorld.y(at) + step[1], DugWorld.z(at) + step[2]);
                if (!dug.world.written.getOrDefault(beside, "").isEmpty() && held.add(beside)) {
                    next.add(beside);
                }
            }
        }
        List<String> floating = new ArrayList<>();
        dug.world.written.forEach((long at, String state) -> {
            if (!state.isEmpty() && !state.startsWith("minecraft:cobweb") && !held.contains(at)) {
                floating.add(dug.name + ": " + state + " hangs in the air at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at) + " in " + where(dug, at));
            }
        });
        return floating;
    }
}
