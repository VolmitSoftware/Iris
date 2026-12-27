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
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class LayoutDraftTest {
    private static final PieceSize SIZE = new PieceSize(5, 3, 4, 1);

    @Test
    public void aPathClimbsOneBlockAtATimeAndBridgesWater() {
        SampleLand river = SampleLand.river(10, 18);
        LayoutDraft draft = draft(river);

        draft.path(0, 0, 30, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);

        place(draft, -10, 0);
        GroundWorks ground = draft.finish().ground();
        for (int x = 0; x <= 30; x++) {
            assertEquals("deck at " + x, river.isWater(x, 0) ? Kind.DECK : Kind.GROUND, ground.at(x, 0).kind());
            assertTrue(ground.at(x, 0).y() > (river.isWater(x, 0) ? river.waterLevel() : river.waterLevel() - 1));
            if (x > 0) {
                assertTrue(Math.abs(ground.at(x, 0).y() - ground.at(x - 1, 0).y()) <= 1);
            }
        }
        assertNull(ground.at(15, 3));
    }

    @Test
    public void groundBesideWaterStaysAboveIt() {
        LayoutDraft draft = draft(SampleLand.river(10, 18));

        draft.pad(new LayoutBounds(5, -2, 9, 2), 60, GroundSurface.NATURAL, 3);

        assertEquals(60, draft.ground(5, 0));
        assertEquals("the bank holds the river", 66, draft.ground(9, 0));
    }

    @Test
    public void softenedEdgesNeverStepMoreThanTheySlope() {
        LayoutDraft draft = draft(SampleLand.flat());
        draft.pad(new LayoutBounds(-3, -3, 3, 3), 76, GroundSurface.NATURAL, 3);

        draft.soften();

        int before = 76;
        for (int x = 4; x < 16; x++) {
            int here = draft.ground(x, 0);
            assertTrue("a slope down at " + x, here <= before && before - here <= 3);
            before = here;
        }
        assertEquals(70, before);
    }

    /** The wall it could have is for steps no slope fits into. Here is room on every side. */
    @Test
    public void aPlatformOnAHillsideRunsOutAsAnUnevenSlope() {
        SampleLand hill = SampleLand.slope(0.5);
        LayoutDraft draft = draft(hill);
        LayoutBounds platform = new LayoutBounds(-6, -6, 6, 6);
        draft.pad(platform, 70, GroundSurface.BARE, 3);

        draft.soften(LayoutDraft.SOFTEN_RISE, palette());

        Set<Integer> ends = new HashSet<>();
        for (int z = -5; z <= 5; z++) {
            int end = 0;
            for (int x = -30; x < 30; x++) {
                int step = height(draft, hill, x + 1, z) - height(draft, hill, x, z);
                assertTrue("a step of " + step + " at " + x + "," + z, Math.abs(step) <= 2);
                if (!platform.contains(x, z) && height(draft, hill, x, z) != hill.ground(x, z)) {
                    assertNull("a wall at " + x + "," + z, draft.column(x, z).surface().fill());
                    end = Math.min(end, x);
                }
            }
            ends.add(end);
        }
        assertTrue("the edge is a line: " + ends, ends.size() > 1);
    }

    @Test
    public void aStepWithNoRoomForASlopeIsHeldByTheWall() {
        IrisMaterialPalette wall = palette();
        LayoutDraft draft = draft(SampleLand.flat());
        draft.pad(new LayoutBounds(0, -6, 9, 6), 74, GroundSurface.paved(palette()), 3);
        draft.pad(new LayoutBounds(-9, -6, -1, 6), 70, GroundSurface.paved(palette()), 3);

        draft.soften(LayoutDraft.SOFTEN_RISE, wall);

        assertEquals(74, draft.ground(0, 0));
        assertSame(wall, draft.column(0, 0).surface().fill());
        assertNull("nothing to hold in the middle", draft.column(5, 0).surface().fill());
    }

    @Test
    public void aLooseColumnGoesWithTheSlope() {
        SampleLand flat = SampleLand.flat();
        LayoutDraft draft = draft(flat);
        draft.pad(new LayoutBounds(-3, -3, 3, 3), 76, GroundSurface.BARE, 3);
        for (int x = 4; x <= 10; x++) {
            draft.loosen(x, 0, 9);
        }

        draft.soften();

        assertTrue("raised", draft.ground(4, 0) > 72);
        for (int x = 4; x <= 10; x++) {
            assertEquals("still cleared at " + x, 9, draft.column(x, 0).headroom());
            assertTrue("a step at " + x, Math.abs(draft.ground(x, 0) - height(draft, flat, x, 1)) <= 2);
        }
    }

    private static int height(LayoutDraft draft, SampleLand land, int x, int z) {
        return draft.isShaped(x, z) ? draft.ground(x, z) : land.ground(x, z);
    }

    /** A yard that rises two blocks at a time, with a path that climbs one at a time. */
    @Test
    public void aPathLiesLevelWithTheGroundBesideIt() {
        LayoutDraft draft = draft(SampleLand.flat());
        for (int x = -24; x <= 24; x++) {
            draft.pad(new LayoutBounds(x, -12, x, 12), 72 + 2 * Math.floorDiv(x, 7), GroundSurface.NATURAL, 3);
        }

        draft.path(-20, 0, 20, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);
        draft.soften();

        for (int x = -20; x <= 20; x++) {
            for (int side : new int[]{-1, 1}) {
                assertEquals("beside the path at " + x, draft.ground(x, side), draft.ground(x, 2 * side));
                assertTrue("a slope from the path at " + x, Math.abs(draft.ground(x, 2 * side) - draft.ground(x, 3 * side)) <= 1);
            }
        }
    }

    @Test
    public void aPathDoesNotDropIntoAHollow() {
        LayoutDraft draft = draft(SampleLand.flat());
        draft.pad(new LayoutBounds(-24, -12, 24, 12), 70, GroundSurface.NATURAL, 3);
        draft.pad(new LayoutBounds(-3, -2, 3, 1), 68, GroundSurface.NATURAL, 3);

        draft.path(-20, 0, 20, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);
        draft.soften();

        for (int x = -20; x <= 20; x++) {
            assertEquals("the path at " + x, 70, draft.ground(x, 0));
        }
    }

    @Test
    public void aCaveThatOpensBesideAPathIsClosedAsFarAsItGoes() {
        LayoutBounds mouth = new LayoutBounds(4, 5, 9, 30);
        LayoutDraft draft = draft(new HollowLand(SampleLand.flat(), mouth, 0, 30));
        draft.path(-20, 0, 20, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);

        draft.closeMouths();

        for (int x = mouth.minX(); x <= mouth.maxX(); x++) {
            for (int z = mouth.minZ(); z <= mouth.maxZ(); z++) {
                assertTrue("open at " + x + "," + z, draft.isShaped(x, z));
                assertEquals(70, draft.ground(x, z));
            }
        }
        assertFalse("the land around it is left alone", draft.isShaped(mouth.maxX() + 1, 20));
    }

    @Test
    public void aCaveThatOpensFarFromEverythingStaysOpen() {
        LayoutDraft draft = draft(new HollowLand(SampleLand.flat(), new LayoutBounds(-4, 24, 4, 32), 0, 30));
        draft.path(-20, 0, 20, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);

        draft.closeMouths();

        assertFalse(draft.isShaped(0, 28));
    }

    @Test
    public void theCavesBesideShapedGroundAreAskedForTogether() {
        LayoutBounds mouth = new LayoutBounds(-6, 8, 6, 30);
        AnnouncedCaves land = new AnnouncedCaves(new HollowLand(SampleLand.flat(), mouth, 0, 30), new LongOpenHashSet(), new AtomicInteger());
        LayoutDraft draft = draft(land);
        draft.path(-20, 0, 20, 0, 3, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);

        draft.closeMouths();

        assertTrue(draft.isShaped(0, 30));
        assertTrue("once beside the path and once for each step into the cave, but was " + land.times(), land.times().get() <= 1 + 32);
    }

    @Test
    public void nothingIsShapedOutOfReach() {
        LayoutDraft draft = draft(SampleLand.flat());

        draft.pad(new LayoutBounds(40, 0, 60, 0), 72, GroundSurface.NATURAL, 3);

        assertTrue(draft.isShaped(48, 0));
        assertFalse(draft.isShaped(49, 0));
        assertFalse(draft.isFree(new LayoutBounds(45, 0, 50, 0), 0));
    }

    @Test
    public void aPathThatLeadsOutOfReachEndsAtItsEdge() {
        LayoutDraft draft = draft(SampleLand.slope(0.5));
        IrisMaterialPalette steps = palette();

        draft.path(30, 0, 60, 0, 5, GroundSurface.paved(palette()), GroundSurface.paved(palette()), 3);
        draft.climb(GroundSurface.paved(steps));

        assertTrue(draft.isShaped(48, 0));
        assertFalse(draft.isShaped(49, 0));
        assertTrue("steps on the way up", IntStream.rangeClosed(31, 48).anyMatch(x -> draft.column(x, 0).surface().top() == steps));
    }

    @Test
    public void objectsKeepTheirDistance() {
        LayoutDraft draft = draft(SampleLand.flat());
        PlannedPiece piece = place(draft, 0, 0);

        assertEquals(new LayoutBounds(-2, -1, 2, 1), piece.plot());
        assertFalse(draft.isFree(new LayoutBounds(2, 0, 4, 0), 0));
        assertTrue(draft.isFree(new LayoutBounds(3, 0, 4, 0), 0));
        assertFalse(draft.isFree(new LayoutBounds(4, 0, 6, 0), 2));
        assertTrue(draft.isFree(new LayoutBounds(5, 0, 6, 0), 2));
    }

    @Test
    public void thePlanSpansWhatItHolds() {
        LayoutDraft draft = draft(SampleLand.flat());
        place(draft, 0, 0);
        draft.shape(9, 4, new GroundColumn(66, Kind.GROUND, GroundSurface.NATURAL, 12));

        LayoutPlan plan = draft.finish();

        assertEquals(new LayoutBounds(-2, -1, 9, 4), plan.bounds());
        assertEquals(66, plan.minY());
        assertEquals(78, plan.maxY());
        assertNull("a plan without objects is none", draft(SampleLand.flat()).finish());
    }

    private static PlannedPiece place(LayoutDraft draft, int x, int z) {
        return draft.place("hut", SIZE, x, 71, z, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
    }

    private static LayoutDraft draft(LayoutTerrain land) {
        return new LayoutDraft(new LayoutContext(null, 0, 71, 0, 48, 1, false, ProceduralInputs.NONE, land, new SamplePieces()));
    }

    /** Land that only answers for caves it was told about. */
    private record AnnouncedCaves(LayoutTerrain land, LongOpenHashSet expected, AtomicInteger times) implements LayoutTerrain {
        @Override
        public int ground(int x, int z) {
            return land.ground(x, z);
        }

        @Override
        public int waterSurface(int x, int z) {
            return land.waterSurface(x, z);
        }

        @Override
        public int minY() {
            return land.minY();
        }

        @Override
        public int maxY() {
            return land.maxY();
        }

        @Override
        public void expectCaves(LongCollection columns) {
            times.incrementAndGet();
            expected.addAll(columns);
        }

        @Override
        public boolean isMouth(int x, int z) {
            assertTrue("asked about " + x + "," + z + " without a word before", expected.contains(GroundWorks.key(x, z)));
            return land.isMouth(x, z);
        }
    }

    private static IrisMaterialPalette palette() {
        return new IrisMaterialPalette().qclear().qadd("minecraft:gravel");
    }
}
