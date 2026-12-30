/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StructurePlacementGridTest {
    @Test
    public void theFirstSpotOfACellIsDeterministicAndKeepsTheSeparation() {
        Set<String> places = new HashSet<>();
        for (int cellX = -4; cellX < 4; cellX++) {
            for (int cellZ = -4; cellZ < 4; cellZ++) {
                int[] first = StructurePlacementGrid.randomSpreadCellChunk(cellX, cellZ, 32, 8, 165745296, 99L);
                assertArrayEquals(first, StructurePlacementGrid.randomSpreadCellChunk(cellX, cellZ, 32, 8, 165745296, 99L));
                int x = first[0] - cellX * 32;
                int z = first[1] - cellZ * 32;
                assertTrue(x >= 0 && x < 24 && z >= 0 && z < 24);
                places.add(x + "," + z);
            }
        }
        assertTrue("cells do not repeat each other", places.size() > 50);
    }

    @Test
    public void mixIsDeterministicAndSensitiveToInputs() {
        assertEquals(StructurePlacementGrid.mix(1L, 2, 3, 4), StructurePlacementGrid.mix(1L, 2, 3, 4));
        assertNotEquals(StructurePlacementGrid.mix(1L, 2, 3, 4), StructurePlacementGrid.mix(1L, 2, 3, 5));
        assertNotEquals(StructurePlacementGrid.mix(1L, 2, 3, 4), StructurePlacementGrid.mix(2L, 2, 3, 4));
    }

    @Test
    public void differentSaltsShiftStartPositions() {
        int same = 0;
        for (int cell = 0; cell < 32; cell++) {
            same += Arrays.equals(StructurePlacementGrid.randomSpreadCellChunk(cell, 0, 32, 8, 10387312, 7L),
                    StructurePlacementGrid.randomSpreadCellChunk(cell, 0, 32, 8, 165745296, 7L)) ? 1 : 0;
        }
        assertTrue(same + " of 32 cells start in the same chunk", same < 3);
    }

    @Test
    public void densityStartIsDeterministicAndPlacementIdScoped() {
        IrisStructurePlacement placement = placement(StructureDistribution.DENSITY);
        placement.setDensity(0.35);
        IrisStructurePlacement secondPlacement = placement(StructureDistribution.DENSITY);
        secondPlacement.setDensity(0.35);
        secondPlacement.setPlacementId("second");
        boolean differsById = false;
        for (int cx = -32; cx <= 32; cx++) {
            for (int cz = -32; cz <= 32; cz++) {
                boolean first = StructurePlacementGrid.startsInChunk(placement, cx, cz, 912345L);
                boolean repeated = StructurePlacementGrid.startsInChunk(placement, cx, cz, 912345L);
                boolean second = StructurePlacementGrid.startsInChunk(secondPlacement, cx, cz, 912345L);
                assertEquals(first, repeated);
                differsById |= first != second;
            }
        }
        assertTrue(differsById);
    }

    @Test
    public void densityBoundariesNeverAndAlwaysStart() {
        IrisStructurePlacement placement = placement(StructureDistribution.DENSITY);
        placement.setDensity(0.0);
        assertFalse(StructurePlacementGrid.startsInChunk(placement, 4, -9, 77L));
        placement.setDensity(1.0);
        assertTrue(StructurePlacementGrid.startsInChunk(placement, 4, -9, 77L));
    }

    @Test
    public void concentricRingCountIsFiniteTotalPlacementCount() {
        IrisStructurePlacement placement = placement(StructureDistribution.CONCENTRIC_RINGS);
        placement.setRingCount(10);
        placement.setRingSpread(3);
        placement.setRingDistance(12);
        long seed = 484848L;
        int lastRing = Math.ceilDiv(placement.getRingCount(), placement.getRingSpread());
        int scanRadius = (lastRing + 2) * placement.getRingDistance();
        int starts = 0;
        for (int cx = -scanRadius; cx <= scanRadius; cx++) {
            for (int cz = -scanRadius; cz <= scanRadius; cz++) {
                if (StructurePlacementGrid.startsInChunk(placement, cx, cz, seed)) {
                    starts++;
                }
            }
        }
        assertEquals(placement.getRingCount(), starts);
        assertNull(StructurePlacementGrid.concentricRingChunk(placement, placement.getRingCount(), seed));
    }

    @Test
    public void placementRngIsStableAndPlacementIdScoped() {
        IrisStructurePlacement placement = placement(StructureDistribution.RANDOM_SPREAD);
        long first = StructurePlacementGrid.placementRng(placement, 7, -11, 123L).getSeed();
        long repeated = StructurePlacementGrid.placementRng(placement, 7, -11, 123L).getSeed();
        placement.setPlacementId("second");
        long secondPlacement = StructurePlacementGrid.placementRng(placement, 7, -11, 123L).getSeed();
        assertEquals(first, repeated);
        assertNotEquals(first, secondPlacement);
    }

    @Test
    public void authoredPlacementIdSeparatesRandomSpreadStarts() {
        IrisStructurePlacement first = placement(StructureDistribution.RANDOM_SPREAD);
        first.setPlacementId("first");
        IrisStructurePlacement second = placement(StructureDistribution.RANDOM_SPREAD);
        second.setPlacementId("second");
        int[] firstStart = StructurePlacementGrid.randomSpreadCellChunk(
                8, -3, first.getSpacing(), first.getSeparation(), StructurePlacementGrid.placementSalt(first), 31337L);
        int[] secondStart = StructurePlacementGrid.randomSpreadCellChunk(
                8, -3, second.getSpacing(), second.getSeparation(), StructurePlacementGrid.placementSalt(second), 31337L);
        assertFalse(firstStart[0] == secondStart[0] && firstStart[1] == secondStart[1]);
    }

    @Test
    public void blankIdsDeriveDistinctStableRandomSpreadGridsFromContent() {
        IrisStructurePlacement first = placement(StructureDistribution.RANDOM_SPREAD);
        IrisStructurePlacement recreatedFirst = placement(StructureDistribution.RANDOM_SPREAD);
        IrisStructurePlacement second = placement(StructureDistribution.RANDOM_SPREAD);
        second.getStructures().clear();
        second.getStructures().add("test:other");

        assertEquals(StructurePlacementGrid.placementSalt(first),
                StructurePlacementGrid.placementSalt(recreatedFirst));
        assertNotEquals(StructurePlacementGrid.placementSalt(first),
                StructurePlacementGrid.placementSalt(second));
        boolean differs = false;
        for (int cell = -8; cell <= 8; cell++) {
            int[] firstStart = StructurePlacementGrid.randomSpreadCellChunk(
                    cell, cell + 3, first.getSpacing(), first.getSeparation(),
                    StructurePlacementGrid.placementSalt(first), 31337L);
            int[] secondStart = StructurePlacementGrid.randomSpreadCellChunk(
                    cell, cell + 3, second.getSpacing(), second.getSeparation(),
                    StructurePlacementGrid.placementSalt(second), 31337L);
            differs |= firstStart[0] != secondStart[0] || firstStart[1] != secondStart[1];
        }
        assertTrue(differs);
    }

    @Test
    public void anonymousIdentityPreservesAuthoredSourceOrder() {
        IrisStructurePlacement first = placement(StructureDistribution.RANDOM_SPREAD);
        first.getStructures().add("test:second");
        IrisStructurePlacement reordered = placement(StructureDistribution.RANDOM_SPREAD);
        reordered.getStructures().clear();
        reordered.getStructures().add("test:second");
        reordered.getStructures().add("test:structure");

        assertNotEquals(StructurePlacementGrid.placementIdentity(first),
                StructurePlacementGrid.placementIdentity(reordered));
        assertNotEquals(StructurePlacementGrid.placementSalt(first),
                StructurePlacementGrid.placementSalt(reordered));
        assertNotEquals(StructurePlacementGrid.placementRng(first, 7, -11, 123L).getSeed(),
                StructurePlacementGrid.placementRng(reordered, 7, -11, 123L).getSeed());
    }

    @Test
    public void blankIdsDeriveDistinctStableConcentricRingsFromContent() {
        IrisStructurePlacement first = placement(StructureDistribution.CONCENTRIC_RINGS);
        IrisStructurePlacement recreatedFirst = placement(StructureDistribution.CONCENTRIC_RINGS);
        IrisStructurePlacement second = placement(StructureDistribution.CONCENTRIC_RINGS);
        second.getStructures().clear();
        second.getStructures().add("test:other");
        first.setRingCount(12);
        recreatedFirst.setRingCount(12);
        second.setRingCount(12);

        boolean differs = false;
        for (int index = 0; index < first.getRingCount(); index++) {
            int[] firstPoint = StructurePlacementGrid.concentricRingChunk(first, index, 77123L);
            int[] recreatedPoint = StructurePlacementGrid.concentricRingChunk(recreatedFirst, index, 77123L);
            int[] secondPoint = StructurePlacementGrid.concentricRingChunk(second, index, 77123L);
            assertEquals(firstPoint[0], recreatedPoint[0]);
            assertEquals(firstPoint[1], recreatedPoint[1]);
            differs |= firstPoint[0] != secondPoint[0] || firstPoint[1] != secondPoint[1];
        }
        assertTrue(differs);
    }

    @Test
    public void derivedPlacementIdentityIncludesPlacementSettings() {
        IrisStructurePlacement first = placement(StructureDistribution.DENSITY);
        IrisStructurePlacement second = placement(StructureDistribution.DENSITY);
        second.setMinHeight(first.getMinHeight() + 1);
        long firstSeed = StructurePlacementGrid.placementRng(first, 9, 14, 42L).getSeed();
        long secondSeed = StructurePlacementGrid.placementRng(second, 9, 14, 42L).getSeed();
        assertNotEquals(firstSeed, secondSeed);
    }

    @Test
    public void theAnchorIsPartOfAnAnonymousIdentity() {
        IrisStructurePlacement surface = placement(StructureDistribution.RANDOM_SPREAD)
                .setAnchor(IrisStructureAnchorMode.SURFACE);
        IrisStructurePlacement buried = placement(StructureDistribution.RANDOM_SPREAD)
                .setAnchor(IrisStructureAnchorMode.HEIGHT_BAND);

        assertNotEquals(StructurePlacementGrid.placementIdentity(surface),
                StructurePlacementGrid.placementIdentity(buried));
        assertNotEquals(StructurePlacementGrid.placementSalt(surface),
                StructurePlacementGrid.placementSalt(buried));
    }

    @Test
    public void explicitPlacementIdentityKeepsRngStableAcrossSettingEdits() {
        IrisStructurePlacement first = placement(StructureDistribution.DENSITY);
        first.setPlacementId("stable");
        IrisStructurePlacement second = placement(StructureDistribution.DENSITY);
        second.setPlacementId("stable");
        second.setMinHeight(first.getMinHeight() + 1);
        second.setDensity(0.75);
        long firstSeed = StructurePlacementGrid.placementRng(first, 9, 14, 42L).getSeed();
        long secondSeed = StructurePlacementGrid.placementRng(second, 9, 14, 42L).getSeed();
        assertEquals(firstSeed, secondSeed);
    }

    private IrisStructurePlacement placement(StructureDistribution distribution) {
        IrisStructurePlacement placement = new IrisStructurePlacement();
        placement.setDistribution(distribution);
        placement.getStructures().add("test:structure");
        placement.setSalt(31415926);
        return placement;
    }

    @Test
    public void visitingStartsInABoxFindsTheChunksTheStartTestAccepts() {
        List<IrisStructurePlacement> placements = List.of(
                new IrisStructurePlacement().setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(7).setSeparation(3),
                new IrisStructurePlacement().setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(1).setSeparation(0),
                new IrisStructurePlacement().setDistribution(StructureDistribution.DENSITY).setDensity(0.02D),
                new IrisStructurePlacement().setDistribution(StructureDistribution.CONCENTRIC_RINGS)
                        .setRingCount(24).setRingDistance(6).setRingSpread(6));
        for (IrisStructurePlacement placement : placements) {
            for (int[] box : new int[][]{{-37, -21, 26, 18}, {-16, -16, -1, -1}, {0, 0, 15, 15}, {5, -9, 5, -9}}) {
                Set<String> expected = new HashSet<>();
                for (int x = box[0]; x <= box[2]; x++) {
                    for (int z = box[1]; z <= box[3]; z++) {
                        if (StructurePlacementGrid.startsInChunk(placement, x, z, 1337L)) {
                            expected.add(x + "," + z);
                        }
                    }
                }
                Set<String> visited = new HashSet<>();
                StructurePlacementGrid.forEachStart(placement, box[0], box[1], box[2], box[3], 1337L,
                        (int x, int z) -> assertTrue(visited.add(x + "," + z)));
                assertEquals(expected, visited);
            }
        }
    }

    @Test
    public void repeatedGridQueriesFollowSeedAndGeometryEvenWhenTheyShareACell() {
        IrisStructurePlacement grid = placement(StructureDistribution.RANDOM_SPREAD);
        for (int spacing : new int[]{14, 24, 14}) {
            for (int separation : new int[]{2, 8, 2}) {
                for (long seed : new long[]{2L, 8L, 2L}) {
                    grid.setSpacing(spacing).setSeparation(separation);
                    List<int[]> expected = StructurePlacementGrid.spots(grid, -1, 0, seed);
                    for (int x = -spacing; x < 0; x++) {
                        for (int z = 0; z < spacing; z++) {
                            boolean present = false;
                            for (int[] spot : expected) {
                                if (spot[0] == x && spot[1] == z) present = true;
                            }
                            assertEquals(present, StructurePlacementGrid.startsInChunk(grid, x, z, seed));
                        }
                    }
                }
            }
        }
    }

    @Test
    public void aCellOffersItsLayoutSeveralSpotsOnItsOwnGround() {
        IrisStructurePlacement placement = placement(StructureDistribution.RANDOM_SPREAD).setSpacing(40).setSeparation(16);
        int salt = StructurePlacementGrid.placementSalt(placement);
        Set<String> starts = new HashSet<>();
        int spots = 0;
        for (int cellX = -3; cellX <= 3; cellX++) {
            for (int cellZ = -3; cellZ <= 3; cellZ++) {
                int[] first = StructurePlacementGrid.randomSpreadCellChunk(cellX, cellZ, 40, 16, salt, 1337L);
                List<int[]> cell = StructurePlacementGrid.spots(placement, first[0], first[1], 1337L);
                assertArrayEquals("the first is where the grid has its start", first, cell.getFirst());
                assertTrue("spots " + cell.size(), cell.size() > 5);
                for (int[] spot : cell) {
                    assertTrue(spot[0] >= cellX * 40 && spot[0] < cellX * 40 + 24 && spot[1] >= cellZ * 40 && spot[1] < cellZ * 40 + 24);
                    assertTrue(StructurePlacementGrid.startsInChunk(placement, spot[0], spot[1], 1337L));
                    assertArrayEquals(first, StructurePlacementGrid.firstSpot(placement, spot[0], spot[1], 1337L));
                    assertTrue("no spot twice", starts.add(spot[0] + "," + spot[1]));
                }
                spots += cell.size();
            }
        }
        assertEquals(spots, starts.size());
        Set<String> visited = new HashSet<>();
        StructurePlacementGrid.forEachStart(placement, -120, -120, 159, 159, 1337L, (int x, int z) -> visited.add(x + "," + z));
        assertEquals(starts, visited);
        Set<String> firsts = new HashSet<>();
        StructurePlacementGrid.forEachFirstSpot(placement, -120, -120, 159, 159, 1337L, (int x, int z) -> firsts.add(x + "," + z));
        assertEquals(49, firsts.size());
    }

    @Test
    public void onlyALayoutLooksForAnotherSpot() {
        IrisStructurePlacement city = new IrisStructurePlacement().setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(24).setSeparation(8);
        city.getNativeStructures().add(new IrisNativeStructure().setStructure("minecraft:ancient_city"));
        Set<String> starts = new HashSet<>();
        StructurePlacementGrid.forEachStart(city, 0, 0, 23, 23, 1337L, (int x, int z) -> starts.add(x + "," + z));
        assertEquals(1, starts.size());
    }
}
