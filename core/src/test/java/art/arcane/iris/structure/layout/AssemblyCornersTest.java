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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.AssemblyReplay.Refusal;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class AssemblyCornersTest {
    private static final long SEEDS = 12;
    /** Under the 70 of the land by more than caves are looked for near the surface. */
    private static final int LEVEL = 20;
    private static final CaveLand ROCK = CaveLand.eastOf(400);
    private static final CaveLand CAVE_WALL = CaveLand.eastOf(1);
    private static final CaveLand IN_THE_OPEN = CaveLand.eastOf(-400);
    private static final CaveLand ONE_CORNER = new CaveLand(SampleLand.flat(), new LayoutBox(new LayoutBounds(1, 1, 60, 60), 0, 40), false);

    private SamplePieces pieces;

    @Before
    public void bind() {
        DungeonSamples.bind();
        pieces = new SamplePieces();
        object("tomb", 9, 7, 11);
        object("house", 9, 12, 9);
        object("cross", 9, 6, 9, door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.NORTH, 3, 1, 0, 3, 3), door(DoorSide.EAST, 8, 1, 3, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aBuriedStartStandsWhereAsManyCornersLieInACaveAsItAsksFor() {
        for (long seed = 0; seed < SEEDS; seed++) {
            assertStands("2", CAVE_WALL, seed);
            assertStands("{\"min\":2,\"max\":4}", CAVE_WALL, seed);
            assertStands("[2,4]", IN_THE_OPEN, seed);
            assertStands("1", ONE_CORNER, seed);
            assertStands("[0,2]", ROCK, seed);
        }
    }

    @Test
    public void aStartWithAnotherNumberOfCornersInACaveIsRefused() {
        for (long seed = 0; seed < SEEDS; seed++) {
            assertRefused(JoinRefusal.FEW_CORNERS, "2", ROCK, seed);
            assertRefused(JoinRefusal.FEW_CORNERS, "2", ONE_CORNER, seed);
            assertRefused(JoinRefusal.MANY_CORNERS, "2", IN_THE_OPEN, seed);
            assertRefused(JoinRefusal.MANY_CORNERS, "[1,3]", IN_THE_OPEN, seed);
        }
    }

    @Test
    public void aSiteDoesNotLookForACaveElsewhere() {
        CaveLand aside = CaveLand.eastOf(12);
        for (long seed = 0; seed < SEEDS; seed++) {
            assertRefused(JoinRefusal.FEW_CORNERS, "2", aside, seed);
        }
    }

    @Test
    public void withoutCornersToAskForTheCavesAreKeptOutAsBefore() {
        String joined = "\"count\":[3,6],\"start\":[{\"place\":[\"cross\"]}],\"pieces\":[{\"place\":[\"cross\"]}]";
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plain = plan("{\"buried\":true," + joined + "}", ROCK, seed, JoinLog.NONE);
            for (String none : List.of("0", "[0,0]", "{\"min\":0,\"max\":0}")) {
                LayoutPlan asked = plan("{\"buried\":true,\"openCorners\":" + none + "," + joined + "}", ROCK, seed, JoinLog.NONE);
                assertEquals(plain.pieces(), asked.pieces());
                assertEquals(written(plain), written(asked));
            }
            assertRefused(JoinRefusal.CAVE, "0", IN_THE_OPEN, seed);
        }
    }

    @Test
    public void theWallsStayOpenToTheCave() {
        String open = "{\"count\":1,\"buried\":true,\"dig\":true,\"openCorners\":%s,\"start\":[{\"place\":[\"den\"]}]}";
        IrisObject den = DungeonSamples.shell(9, 7, 9, false);
        for (Iterator<IrisBlockVector> at = den.getBlocks().keys(); at.hasNext(); ) {
            if (at.next().getBlockY() == 0) {
                at.remove();
            }
        }
        object("den", 9, 7, 9, den);
        DugWorld.Caves caves = (x, y, z) -> CAVE_WALL.isCave(x, y, z) ? "" : null;
        LayoutPlan met = plan(open.formatted("2"), CAVE_WALL, 1, JoinLog.NONE);
        LayoutPlan closed = plan(open.formatted("0"), SampleLand.flat(), 1, JoinLog.NONE);
        LayoutBounds walls = ((AssemblyDrawing) met.drawing()).pieces().getFirst().box().columns();

        assertEquals("the same place", closed.pieces(), met.pieces());
        assertEquals(0, outside(new DugWorld(CAVE_WALL, caves).build(DungeonSamples.data, "test", met), walls));
        assertTrue("a wall against the cave", outside(new DugWorld(CAVE_WALL, caves).build(DungeonSamples.data, "test", closed), walls) > 0);
    }

    @Test
    public void whatGoesOnFromTheStartMayMeetTheCaveToo() {
        int met = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = plan("{\"count\":[2,5],\"buried\":true,\"openCorners\":2,\"start\":[{\"place\":[\"cross\"]}],\"pieces\":[{\"place\":[\"cross\"]}]}", CAVE_WALL, seed, JoinLog.NONE);
            List<FittedPiece> built = ((AssemblyDrawing) plan.drawing()).pieces();
            met += (int) built.stream().skip(1).filter(piece -> CAVE_WALL.isNearCaveRoom(piece.box())).count();
        }
        assertTrue(met + " pieces", met > 10);
    }

    @Test
    public void aCaveThatOverwritesWhatIsBuiltInItIsStillRefused() {
        CaveLand water = new CaveLand(IN_THE_OPEN.land(), IN_THE_OPEN.cave(), true);
        assertRefused(JoinRefusal.CAVE, "[2,4]", water, 3);
    }

    @Test
    public void landThatLeavesItsCavesOutIsNotAsked() {
        assertStands("2", SampleLand.flat(), 3);
    }

    @Test
    public void aStartOnTheSurfaceIsNotAsked() {
        assertNotNull(plan("{\"count\":1,\"buried\":true,\"openCorners\":2,\"start\":[{\"place\":[\"house\"],\"sink\":6}]}", ROCK, 3, JoinLog.NONE));
    }

    private void assertStands(String corners, LayoutTerrain land, long seed) {
        LayoutPlan plan = plan(alone(corners), land, seed, JoinLog.NONE);
        assertNotNull(corners + " seed " + seed, plan);
        assertEquals(LEVEL, ((AssemblyDrawing) plan.drawing()).pieces().getFirst().y());
    }

    private void assertRefused(JoinRefusal reason, String corners, LayoutTerrain land, long seed) {
        JoinLog log = JoinLog.recording();
        LayoutContext context = context(land, seed, log);
        assertNull(corners + " seed " + seed, layout(alone(corners)).plan(context));
        List<String> reasons = log.refusals().stream().map(Refusal::reason).distinct().toList();
        assertEquals(List.of(reason.text()), reasons);
        assertEquals(reason.ofSite(), context.objections().most());
        assertEquals("a reason of its own", reason != JoinRefusal.CAVE, context.objections().most() == LayoutRefusal.NOT_AT_A_CAVE);
        assertFalse(reason.text().endsWith("."));
    }

    private static String alone(String corners) {
        return "{\"count\":1,\"buried\":true,\"openCorners\":" + corners + ",\"start\":[{\"place\":[\"tomb\"]}]}";
    }

    private static List<Long> written(LayoutPlan plan) {
        return new ArrayList<>(DugWorld.solid(ROCK).build(DungeonSamples.data, "test", plan).written.keySet());
    }

    private static long outside(DugWorld world, LayoutBounds walls) {
        return world.written.keySet().stream().filter(at -> !walls.contains(DugWorld.x(at), DugWorld.z(at))).count();
    }

    private LayoutPlan plan(String json, LayoutTerrain land, long seed, JoinLog log) {
        return layout(json).plan(context(land, seed, log));
    }

    private LayoutContext context(LayoutTerrain land, long seed, JoinLog log) {
        return new LayoutContext(DungeonSamples.data, 0, LEVEL, 0, true, 64, seed, false, ProceduralInputs.NONE, land, pieces, new SiteObjects(DungeonSamples.data), new LayoutObjections(), log);
    }

    private static IrisAssemblyLayout layout(String json) {
        return DungeonSamples.gson.fromJson(json, IrisAssemblyLayout.class);
    }

    private void object(String key, int width, int height, int depth, IrisObjectDoor... doors) {
        object(key, width, height, depth, DungeonSamples.shell(width, height, depth, false), doors);
    }

    private void object(String key, int width, int height, int depth, IrisObject object, IrisObjectDoor... doors) {
        doReturn(object).when(DungeonSamples.data).load(IrisObject.class, key, false);
        pieces.with(key, width, depth, height).doors(key, doors);
    }
}
