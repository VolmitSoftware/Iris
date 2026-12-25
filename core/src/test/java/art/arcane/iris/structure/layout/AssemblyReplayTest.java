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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.AssemblyReplay.Refusal;
import art.arcane.iris.structure.placement.AssemblyReplay.Step;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class AssemblyReplayTest {
    private static final String CRYPT = """
            {"count":[6,9],"buried":true,"depth":%d,"cover":%d,"start":[{"place":["cross"]}],"caps":[{"place":["niche"]}],
             "pieces":[{"place":["hall"],"max":2},{"place":["cross"],"weight":3},{"place":["vault"],"zone":[0.5,1]},{"place":["sluice"]}]}""";

    private SamplePieces pieces;

    @Before
    public void bind() {
        DungeonSamples.bind();
        pieces = new SamplePieces();
        object("hall", 7, 6, 9, door(DoorSide.SOUTH, 2, 1, 8, 3, 3), door(DoorSide.NORTH, 2, 1, 0, 3, 3));
        object("cross", 9, 6, 9, door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.NORTH, 3, 1, 0, 3, 3), door(DoorSide.EAST, 8, 1, 3, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3));
        object("vault", 11, 9, 10, door(DoorSide.SOUTH, 4, 1, 9, 3, 3));
        object("spire", 11, 60, 10, door(DoorSide.SOUTH, 4, 1, 9, 3, 3));
        object("niche", 5, 5, 3, door(DoorSide.SOUTH, 1, 1, 2, 3, 3));
        object("sluice", 7, 6, 7, door(DoorSide.SOUTH, 2, 1, 6, 3, 3).setKind("sewer"));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void everyStepIsAnObjectOfTheSiteWithTheDoorItWasJoinedTo() {
        for (long seed = 0; seed < 8; seed++) {
            JoinLog log = JoinLog.recording();
            LayoutAttempt attempt = attempt(CRYPT.formatted(16, 3), 4, seed, log);
            AssemblyReplay replay = LayoutPlacer.replay(attempt, log);

            List<PlacedStructurePiece> placed = attempt.site().pieces();
            assertEquals(placed.size(), replay.steps().size());
            for (int index = 0; index < placed.size(); index++) {
                Step step = replay.steps().get(index);
                assertEquals(placed.get(index).getObject().getLoadKey(), step.key());
                assertEquals(AssemblyReplay.Footprint.of(placed.get(index)), step.bounds());
                if (index == 0 || index == placed.size() - 1) {
                    assertNull("the start and what is dug", step.door());
                } else {
                    assertNotNull(step.key(), step.door());
                }
            }
            assertEquals("COMPLETE \u00b7 " + (placed.size() - 1) + " pieces", replay.outcome());
        }
    }

    @Test
    public void whatWasTurnedDownSaysWhy() {
        Set<String> reasons = new HashSet<>();
        for (long seed = 0; seed < 8; seed++) {
            JoinLog log = JoinLog.recording();
            AssemblyReplay replay = LayoutPlacer.replay(attempt(CRYPT.formatted(16, 3), 2, seed, log), log);
            for (Refusal refusal : replay.refusals()) {
                assertTrue(refusal.placed() >= 1 && refusal.placed() < replay.steps().size() || replay.steps().isEmpty());
                assertNotNull(refusal.door());
                reasons.add(refusal.key() + ": " + refusal.reason());
            }
            assertEquals("each once", replay.refusals().size(), new HashSet<>(replay.refusals()).size());
        }
        assertTrue(reasons.toString(), reasons.contains("hall: " + JoinRefusal.MAX_REACHED.text()));
        assertTrue(reasons.toString(), reasons.contains("cross: " + JoinRefusal.OVERLAP.text()));
        assertTrue(reasons.toString(), reasons.contains("cross: " + JoinRefusal.OUT_OF_REACH.text()));
        assertTrue(reasons.toString(), reasons.contains("vault: " + JoinRefusal.ZONE.text()));
        assertTrue(reasons.toString(), reasons.contains("sluice: " + JoinRefusal.NO_MATCHING_DOOR.text()));
    }

    @Test
    public void aRefusedSiteStillTellsWhatWasTried() {
        JoinLog log = JoinLog.recording();
        LayoutAttempt attempt = attempt("""
                {"count":2,"buried":true,"depth":4,"cover":3,"start":[{"place":["cross"]}],"pieces":[{"place":["spire"],"min":1}]}""", 4, 1, log);
        AssemblyReplay replay = LayoutPlacer.replay(attempt, log);

        assertNull(attempt.site());
        assertEquals("NO ROOM \u00b7 0 pieces", replay.outcome());
        assertEquals(Set.of(JoinRefusal.NO_COVER.text()), new HashSet<>(replay.refusals().stream().map(Refusal::reason).toList()));
        assertTrue(replay.refusals().stream().allMatch(refusal -> refusal.bounds() != null && refusal.placed() == 1));
    }

    @Test
    public void worldGenerationKeepsNothing() {
        LayoutAttempt attempt = attempt(CRYPT.formatted(16, 3), 4, 1, JoinLog.NONE);

        assertNotNull(attempt.site());
        assertEquals(List.of(), JoinLog.NONE.refusals());
    }

    private LayoutAttempt attempt(String json, int chunks, long seed, JoinLog log) {
        IrisStructure structure = new IrisStructure().setMaxSizeChunks(chunks)
                .setLayout(new IrisStructureLayout().setAssembly(DungeonSamples.gson.fromJson(json, IrisAssemblyLayout.class)));
        return LayoutSite.plan(DungeonSamples.data, structure, pieces, SampleLand.flat(), 0, 70, 0, seed, false, ProceduralInputs.NONE, log);
    }

    private void object(String key, int width, int height, int depth, IrisObjectDoor... doors) {
        IrisObject object = DungeonSamples.shell(width, height, depth, false);
        object.setLoadKey(key);
        doReturn(object).when(DungeonSamples.data).load(IrisObject.class, key, false);
        pieces.with(key, width, depth, height).doors(key, doors);
    }
}
