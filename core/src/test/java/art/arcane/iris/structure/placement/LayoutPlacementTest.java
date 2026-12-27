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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.IrisDecorationStep;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.IrisLayoutPiece;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.SitePattern;
import art.arcane.iris.structure.layout.WallCorner;
import art.arcane.iris.structure.nativegen.GenerationWritePolicy;
import art.arcane.iris.structure.nativegen.ImportedFeaturePolicy;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.placement.IrisStructureLocator.LocateResult;
import art.arcane.iris.structure.placement.IrisStructureLocator.ResolvedPlacement;
import art.arcane.iris.structure.placement.IrisStructureLocator.StandIn;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeaturePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class LayoutPlacementTest {
    private static final String CIRCLE = "circle";
    private static final String CAMP = "camp";
    private static final int AREA = 4;
    private static final int WIDE_AREA = 8;
    /** The sites of {@link #theSameSitesStandAmongManyRivals}. */
    private static final String CROWDED = "camp -124 -124, camp -117 -10, camp -115 59, circle -127 128, camp -105 -68, circle -110 25, circle -96 91, camp -61 -91, camp -57 -29, camp -64 22, circle -60 63, "
            + "camp -62 115, circle -25 -39, circle -25 16, camp -2 -82, circle -8 55, camp 13 16, camp 16 -26, camp 29 113, camp 45 68, camp 51 -85, circle 84 -68, "
            + "camp 81 10, camp 84 74, camp 91 131, camp 124 -70, camp 115 -31, camp 129 23, camp 128 79, camp 134 130";
    private static final String APART = "camp -124 -124, circle -117 -29, camp -115 59, circle -127 128, circle -107 -80, circle -72 38, circle -64 -102, camp -57 -29, camp -62 115, circle -25 16, circle -8 55, "
            + "circle 14 -73, camp 16 -26, circle 35 126, circle 57 -75, circle 91 0, camp 84 74, circle 85 115, camp 124 -70, circle 129 -26, camp 134 130";
    private static final IrisStructureLocator.CandidateFilter ANYWHERE = (chunkX, chunkZ) -> true;

    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void gotoLeadsToTheSiteThatIsGenerated() {
        Engine engine = engine(spread());

        LocateResult found = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        assertTrue(found.found());

        ResolvedPlacement generated = null;
        for (int chunkX = -12; chunkX <= 12; chunkX++) {
            for (int chunkZ = -12; chunkZ <= 12; chunkZ++) {
                ResolvedPlacement resolved = resolve(engine, chunkX, chunkZ);
                if (resolved != null && resolved.originX() == found.originX() && resolved.originZ() == found.originZ()) {
                    generated = resolved;
                }
            }
        }
        assertNotNull("a site is generated where goto leads", generated);
        assertEquals(generated.baseY(), found.baseY());
        assertTrue(generated.site().plan().bounds().contains(found.originX(), found.originZ()));
        assertEquals(generated.site().plan().pieces().size(), generated.pieces().size());
    }

    @Test(timeout = 120_000)
    public void aSearchThatRunsOutOfTimeLeadsToTheNearestSiteItKnows() {
        Engine quick = engine(spread());
        LocateResult site = IrisStructureLocator.locate(quick, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        LocateResult other = IrisStructureLocator.locate(quick, CIRCLE, site.originX() + 400, site.originZ(), 100, ANYWHERE, 60_000);
        BiPredicate<Integer, Integer> eitherSite = (chunkX, chunkZ) -> isIn(site, chunkX, chunkZ) || isIn(other, chunkX, chunkZ);
        int x = (site.originX() + other.originX()) / 2 + 40;
        int z = (site.originZ() + other.originZ()) / 2;
        while (distanceToChunk(site, x, z) > distanceToChunk(other, x, z)) {
            x--;
        }
        assertTrue("the other site may still be nearer", distanceToChunk(other, x, z) < Math.hypot(x - site.originX(), z - site.originZ()));

        CountDownLatch ground = new CountDownLatch(1);
        try {
            Engine slow = engine((blockX, blockZ) -> near(other, blockX, blockZ), ground, spread());
            assertEquals("planned before the clock runs", site, IrisStructureLocator.locate(slow, CIRCLE, x, z, 100,
                    (chunkX, chunkZ) -> isIn(site, chunkX, chunkZ), 60_000));
            assertEquals(site, IrisStructureLocator.locate(slow, CIRCLE, x, z, 100, eitherSite::test, 4_000));
        } finally {
            ground.countDown();
        }
    }

    private static boolean isIn(LocateResult site, int chunkX, int chunkZ) {
        return chunkX == site.originX() >> 4 && chunkZ == site.originZ() >> 4;
    }

    /** How near a start in the chunk of the site could be. */
    private static double distanceToChunk(LocateResult site, int x, int z) {
        int minX = site.originX() >> 4 << 4;
        int minZ = site.originZ() >> 4 << 4;
        return Math.hypot(x - Math.clamp(x, minX, minX + 15), z - Math.clamp(z, minZ, minZ + 15));
    }

    @Test
    public void aSearchLooksNoFartherThanTheNearestSite() {
        LocateResult nearest = IrisStructureLocator.locate(engine(spread()), CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        double[] farthest = new double[1];
        Engine watched = engine((x, z) -> {
            farthest[0] = Math.max(farthest[0], Math.hypot(x, z));
            return false;
        }, new CountDownLatch(0), spread());

        assertEquals(nearest, IrisStructureLocator.locate(watched, CIRCLE, 0, 0, 100, ANYWHERE, 60_000));
        double reach = Math.hypot(nearest.originX(), nearest.originZ()) + 64;
        assertTrue(farthest[0] + " of " + reach, farthest[0] < reach);
    }

    private static boolean near(LocateResult site, int x, int z) {
        return Math.abs(x - site.originX()) <= 64 && Math.abs(z - site.originZ()) <= 64;
    }

    @Test
    public void aStartThatDrewAnotherStructureIsRuledOutWithoutLookingAtTheGround() {
        Engine engine = engine(spread().setStructures(new KList<>(CIRCLE, CAMP)));
        int circles = 0;
        int camps = 0;
        for (int chunkX = -30; chunkX <= 30; chunkX++) {
            for (int chunkZ = -30; chunkZ <= 30; chunkZ++) {
                boolean circle = IrisStructureLocator.mayStartInChunk(engine, CIRCLE, chunkX, chunkZ);
                boolean camp = IrisStructureLocator.mayStartInChunk(engine, CAMP, chunkX, chunkZ);
                assertFalse("both at " + chunkX + "," + chunkZ, circle && camp);
                ResolvedPlacement resolved = resolve(engine, chunkX, chunkZ);
                if (resolved != null) {
                    assertEquals(resolved.structureKey().equals(CIRCLE), circle);
                    assertEquals(resolved.structureKey().equals(CAMP), camp);
                }
                circles += circle ? 1 : 0;
                camps += camp ? 1 : 0;
            }
        }
        assertTrue(circles + " circles, " + camps + " camps", circles > 10 && camps > 10);
    }

    @Test
    public void landThatOnlyRiversMadeLevelTakesNoSiteAndIsToldWithoutThem() {
        Engine engine = engine(everywhere(1));
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenThrow(new AssertionError("asked for the ground the rivers leave"));
        addNaturalLand(engine, (x, z) -> 80 + 3 * x);

        for (int[] chunk : chunks()) {
            assertNull(resolve(engine, chunk[0], chunk[1]));
            assertTrue(StructurePlacementScope.startsAt(engine, chunk[0], chunk[1], IrisStructurePlacement::hasIrisStructures).isEmpty());
            assertFalse(IrisStructureLocator.mayStartInChunk(engine, CIRCLE, chunk[0], chunk[1]));
        }
    }

    @Test
    public void theLandBeforeRiversIsSampledOnceForASite() {
        Engine engine = engine(everywhere(1));
        Map<Long, Integer> sampled = new HashMap<>();
        addNaturalLand(engine, (x, z) -> {
            sampled.merge(chunkOf(x, z), 1, Integer::sum);
            return 80;
        });

        assertFalse(StructurePlacementScope.startsAt(engine, 3, 4, IrisStructurePlacement::hasIrisStructures).isEmpty());
        assertFalse(StructurePlacementScope.startsAt(engine, 3, 4, IrisStructurePlacement::hasIrisStructures).isEmpty());

        // The start asks for the ground below it before the plan does.
        assertTrue(sampled.size() > 100);
        assertEquals(sampled.size() + 1, sampled.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    public void landThatRiversRaisedOutOfTheSeaTakesNoSite() {
        Engine engine = engine(everywhere(1));
        addNaturalLand(engine, (x, z) -> -30);

        for (int[] chunk : chunks()) {
            assertNull(resolve(engine, chunk[0], chunk[1]));
        }
    }

    /** Some of the land is too steep before rivers, some after them and some never. */
    @Test
    public void theSearchFindsTheSitesThatAreGeneratedAndNoOthers() {
        Engine engine = engine(spread());
        addNaturalLand(engine, (x, z) -> Math.floorMod(x, 700) < 250 ? 80 + 3 * Math.floorMod(x, 250) : 80);
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            int z = call.getArgument(1);
            return Math.floorMod(z, 700) < 250 ? 80 + 3 * Math.floorMod(z, 250) : 80;
        });
        int radius = 40;
        Map<String, Long> generated = new HashMap<>();
        int refused = 0;
        for (int chunkX = -radius; chunkX <= radius; chunkX++) {
            for (int chunkZ = -radius; chunkZ <= radius; chunkZ++) {
                ResolvedPlacement resolved = resolve(engine, chunkX, chunkZ);
                if (resolved != null) {
                    generated.put(resolved.originX() + "," + resolved.originZ(), chunkOf(chunkX, chunkZ));
                } else if (StructurePlacementGrid.startsInChunk(spread(), chunkX, chunkZ, engine.getSeedManager().getMantle())) {
                    refused++;
                }
            }
        }

        Set<String> found = new HashSet<>();
        // A site is found at one of its pieces, which may stand outside the chunk it starts in.
        Set<Long> taken = new HashSet<>();
        LocateResult next = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, radius, ANYWHERE, 60_000);
        while (next.found()) {
            String site = next.originX() + "," + next.originZ();
            found.add(site);
            assertNotNull("generated at " + site, generated.get(site));
            assertTrue("the search ends", taken.add(generated.get(site)));
            next = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, radius, (chunkX, chunkZ) -> !taken.contains(chunkOf(chunkX, chunkZ)), 60_000);
        }

        assertEquals(generated.keySet(), found);
        assertTrue(generated.size() + " stand, " + refused + " refused", generated.size() > 10 && refused > 10);
    }

    /** Three of ten strips of land are too steep before rivers, and as many others after them. */
    private static Engine engineOnBrokenLand(IrisStructurePlacement... placements) {
        Engine engine = engine(placements);
        addNaturalLand(engine, (x, z) -> Math.floorMod(x, 200) < 60 ? 80 + 3 * Math.floorMod(x, 200) : 80);
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            int z = call.getArgument(1);
            return Math.floorMod(z, 200) < 60 ? 80 + 3 * Math.floorMod(z, 200) : 80;
        });
        return engine;
    }

    @Test
    public void aSiteThatIsRefusedStandsAtAnotherSpotOfItsCell() {
        IrisStructurePlacement circles = spread().setSpacing(24).setSeparation(8);
        Engine engine = engineOnBrokenLand(circles);
        long seed = engine.getSeedManager().getMantle();
        int cells = 0;
        int first = 0;
        int standing = 0;
        for (int cellX = -3; cellX <= 3; cellX++) {
            for (int cellZ = -3; cellZ <= 3; cellZ++) {
                int[] start = StructurePlacementGrid.randomSpreadCellChunk(cellX, cellZ, 24, 8, StructurePlacementGrid.placementSalt(circles), seed);
                int found = 0;
                for (int[] spot : StructurePlacementGrid.spots(circles, start[0], start[1], seed)) {
                    found += resolve(engine, spot[0], spot[1]) == null ? 0 : 1;
                }
                assertTrue("one structure in a cell, not " + found, found <= 1);
                cells++;
                standing += found;
                first += resolve(engine, start[0], start[1]) == null ? 0 : 1;
            }
        }
        assertTrue(first + " of " + cells + " stand at their first spot", first < cells * 2 / 3);
        assertTrue(standing + " of " + cells + " stand", standing >= cells * 0.95);
    }

    /** A look at the land costs little next to a plan, so the spots where one is likely to fit come first. */
    @Test
    public void aCellTriesItsLevelSpotsFirst() {
        IrisStructurePlacement sites = spread().setSpacing(24).setSeparation(8).setStructures(new KList<>(CIRCLE, CAMP));
        Engine engine = engine(sites);
        addNaturalLand(engine, (x, z) -> Math.floorMod(z, 200) < 100 ? 80 + 3 * Math.floorMod(z, 200) : 80);
        long seed = engine.getSeedManager().getMantle();
        int changed = 0;
        for (int cell = -8; cell <= 8; cell++) {
            int[] first = StructurePlacementGrid.randomSpreadCellChunk(cell, cell, 24, 8, StructurePlacementGrid.placementSalt(sites), seed);
            List<String> given = StructurePlacementGrid.spots(sites, first[0], first[1], seed).stream().map(Arrays::toString).toList();
            List<int[]> tried = LayoutSiteIndex.of(engine).spots(sites, first[0], first[1]);
            assertArrayEquals(first, tried.getFirst());
            assertEquals(Set.copyOf(given), Set.copyOf(tried.stream().map(Arrays::toString).toList()));
            for (int index = 2; index < tried.size(); index++) {
                int[] spot = tried.get(index);
                int[] before = tried.get(index - 1);
                int turn = StructurePlacementGrid.turn(sites, spot[0], spot[1], seed);
                int turnBefore = StructurePlacementGrid.turn(sites, before[0], before[1], seed);
                assertTrue("what the cell draws comes first", turnBefore <= turn);
                assertTrue("a level spot after a steep one", turnBefore < turn || isLevel(before, 16) || !isLevel(spot, 24));
            }
            changed += given.equals(tried.stream().map(Arrays::toString).toList()) ? 0 : 1;
        }
        assertTrue("cells " + changed, changed > 8);
    }

    private static boolean isLevel(int[] chunk, int reach) {
        int north = Math.floorMod(chunk[1] * 16 + 8 - reach, 200);
        return north >= 100 && north + 2 * reach <= 200;
    }

    @Test
    public void theSpotACellSettlesOnIsTheSameWhoeverAsksFirst() {
        IrisStructurePlacement[] placements = {spread().setSpacing(16).setSeparation(6), spread().setSpacing(20).setSeparation(8).setSalt(5).setStructures(new KList<>(CAMP))};
        List<int[]> chunks = chunks(20);
        List<String> forwards = settled(engineOnBrokenLand(placements), chunks);
        Collections.reverse(chunks);
        List<String> backwards = settled(engineOnBrokenLand(placements), chunks);
        Collections.shuffle(chunks, new Random(9));

        assertTrue("sites " + forwards.size(), forwards.size() > 6);
        assertEquals(forwards, backwards);
        assertEquals(forwards, settled(engineOnBrokenLand(placements), chunks));
    }

    private static List<String> settled(Engine engine, List<int[]> chunks) {
        List<String> found = new ArrayList<>();
        for (int[] chunk : chunks) {
            for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(engine, chunk[0], chunk[1], IrisStructurePlacement::hasIrisStructures)) {
                ResolvedPlacement resolved = IrisStructureLocator.resolvePlacement(engine, placement, chunk[0], chunk[1]);
                if (resolved != null) {
                    found.add(resolved.structureKey() + " " + chunk[0] + "," + chunk[1] + " " + resolved.originX() + "," + resolved.originZ());
                }
            }
        }
        Collections.sort(found);
        return found;
    }

    /** Told without the rivers, so it is the first spot that the land before them leaves room at. */
    @Test
    public void aMapShowsEveryCellOnce() {
        IrisStructurePlacement circles = spread().setSpacing(24).setSeparation(8);
        Engine engine = engineOnBrokenLand(circles);
        long seed = engine.getSeedManager().getMantle();
        Set<Long> cells = new HashSet<>();
        for (int[] chunk : chunks(30)) {
            if (StructurePlacementScope.expectedAt(engine, chunk[0], chunk[1], IrisStructurePlacement::hasIrisStructures).isEmpty()) {
                continue;
            }
            int[] first = StructurePlacementGrid.firstSpot(circles, chunk[0], chunk[1], seed);
            assertTrue(cells.add(chunkOf(first[0], first[1])));
            assertArrayEquals(chunk, LayoutSiteIndex.of(engine).spots(circles, chunk[0], chunk[1]).stream()
                    .filter(spot -> IrisStructureLocator.standsBeforeRivers(engine, circles, spot[0], spot[1])).findFirst().orElseThrow());
        }
        assertTrue("cells " + cells.size(), cells.size() > 3);
    }

    /** The ground of a start is what the terrain around it is held back for, so a spot its cell does not need takes none. */
    @Test
    public void aSpotThatItsCellDoesNotNeedTakesNoGround() {
        IrisStructurePlacement circles = spread().setSpacing(24).setSeparation(8);
        Engine engine = engineOnBrokenLand(circles);
        int taken = 0;
        int standing = 0;
        for (int[] chunk : chunks(30)) {
            for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(engine, chunk[0], chunk[1], IrisStructurePlacement::hasIrisStructures)) {
                taken += IrisStructureLocator.siteGround(engine, placement, chunk[0], chunk[1]) == null ? 0 : 1;
                standing += IrisStructureLocator.resolvePlacement(engine, placement, chunk[0], chunk[1]) == null ? 0 : 1;
            }
        }
        assertTrue("sites " + standing, standing > 3);
        assertEquals(standing, taken);
    }

    @Test
    public void aCloselySpacedTypeIsSearchedToTheEndOfTheRadius() {
        int spacing = 2;
        int farthest = 90;
        assertTrue("within the first 4,096 cells", 4 * (farthest / spacing) * (farthest / spacing) > 4_096);
        IrisStructurePlacement close = spread().setSpacing(spacing).setSeparation(1);

        LocateResult found = IrisStructureLocator.locate(engine(close), CIRCLE, 0, 0, 100, (chunkX, chunkZ) -> chunkX >= farthest, 60_000);

        assertTrue(found.status().name(), found.found());
        assertTrue(found.originX() >> 4 >= farthest);
    }

    /** The asked keys, the radius in cells of nine chunks and the starts that are out of the question. */
    private static StandIn standIn(Engine engine, Set<String> keys, int radius, long nearerThan, IrisStructureLocator.CandidateFilter filter) {
        return IrisStructureLocator.locateStandIn(engine, keys, 0, 0, radius, nearerThan, filter, (structures, chunks) -> List.of(), 60_000);
    }

    @Test
    public void aSearchForAStructureOfMinecraftLeadsToTheNearestOneThatStandsInForIt() {
        Engine engine = engine(spread(), spread().setStructures(new KList<>(CAMP)).setSalt(5));
        LocateResult circle = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        LocateResult camp = IrisStructureLocator.locate(engine, CAMP, 0, 0, 100, ANYWHERE, 60_000);

        assertNull("asks for neither", standIn(engine, Set.of("minecraft:mansion"), 100, Long.MAX_VALUE, ANYWHERE));
        StandIn stronghold = standIn(engine, Set.of("minecraft:stronghold"), 100, Long.MAX_VALUE, ANYWHERE);
        StandIn village = standIn(engine, Set.of("minecraft:village_plains", "minecraft:mansion"), 100, Long.MAX_VALUE, ANYWHERE);
        assertEquals("minecraft:stronghold", stronghold.key());
        assertEquals("minecraft:village_plains", village.key());
        assertTrue(planAt(engine, CIRCLE, stronghold).bounds().contains(circle.originX(), circle.originZ()));
        assertTrue(planAt(engine, CAMP, village).bounds().contains(camp.originX(), camp.originZ()));
        assertEquals("the middle of the site", middle(planAt(engine, CIRCLE, stronghold)), List.of(stronghold.goal().getX(), stronghold.goal().getZ()));

        StandIn nearest = Math.hypot(circle.originX(), circle.originZ()) < Math.hypot(camp.originX(), camp.originZ()) ? stronghold : village;
        assertEquals(nearest, standIn(engine, Set.of("minecraft:village_plains", "minecraft:stronghold"), 100, Long.MAX_VALUE, ANYWHERE));
        assertEquals("/iris goto knows it by that name too", circle, IrisStructureLocator.locate(engine, "minecraft:stronghold", 0, 0, 100, ANYWHERE, 60_000));
    }

    @Test
    public void aSearchForAStandInKeepsToItsRadiusAndToWhatIsNearerThanTheOneAlreadyKnown() {
        Engine engine = engine(spread());
        Set<String> asked = Set.of("minecraft:stronghold");
        IrisStructureLocator.CandidateFilter far = (chunkX, chunkZ) -> chunkX >= 30;

        assertNull("three cells are 27 chunks", standIn(engine, asked, 3, Long.MAX_VALUE, far));
        StandIn beyond = standIn(engine, asked, 6, Long.MAX_VALUE, far);
        assertTrue(beyond.chunkX() >= 30 && beyond.chunkX() <= 54);

        LocateResult known = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        long distance = (long) known.originX() * known.originX() + (long) known.originZ() * known.originZ();
        assertNull(standIn(engine, asked, 100, distance, ANYWHERE));
        assertNotNull(standIn(engine, asked, 100, distance + 1, ANYWHERE));
    }

    @Test
    public void aGridWithNothingNearHoldsUpNoOther() {
        int empty = 60;
        IrisStructurePlacement circles = spread();
        IrisStructurePlacement camps = spread().setStructures(new KList<>(CAMP)).setSalt(5);
        double[] farthest = new double[1];
        Engine engine = engine((x, z) -> {
            farthest[0] = Math.max(farthest[0], Math.hypot(x, z));
            return false;
        }, new CountDownLatch(0), circles, camps);
        long seed = engine.getSeedManager().getMantle();

        StandIn found = standIn(engine, Set.of("minecraft:stronghold", "minecraft:village_plains"), 100, Long.MAX_VALUE, (chunkX, chunkZ) ->
                Math.max(Math.abs(chunkX), Math.abs(chunkZ)) >= empty || !StructurePlacementGrid.startsInChunk(circles, chunkX, chunkZ, seed));

        assertEquals("minecraft:village_plains", found.key());
        assertTrue("looked " + farthest[0] + " blocks away", farthest[0] < 16 * empty / 2);
    }

    @Test
    public void aStartInTheLandOfAnOlderPackAnswersWhenItIsTheNearest() {
        Engine engine = engine(spread());
        IrisStructureLocator.OlderStart older = new IrisStructureLocator.OlderStart(CIRCLE, 0, 0, new IrisPosition(3, 90, 4));

        StandIn found = IrisStructureLocator.locateStandIn(engine, Set.of("minecraft:stronghold"), 0, 0, 10, Long.MAX_VALUE, ANYWHERE, (structures, chunks) -> {
            assertEquals(Set.of(CIRCLE), structures);
            assertEquals(90, chunks);
            return List.of(older);
        }, 60_000);

        assertEquals(new StandIn("minecraft:stronghold", 0, 0, older.known()), found);
    }

    @Test
    public void aStartThatASearchHasFoundIsNotPlannedAgain() {
        AtomicInteger asked = new AtomicInteger();
        Engine engine = engine((x, z) -> {
            asked.incrementAndGet();
            return false;
        }, new CountDownLatch(0), spread());
        StandIn found = standIn(engine, Set.of("minecraft:stronghold"), 100, Long.MAX_VALUE, ANYWHERE);
        int first = asked.getAndSet(0);

        assertEquals(found, standIn(engine, Set.of("minecraft:stronghold"), 100, Long.MAX_VALUE, ANYWHERE));
        assertTrue(first > 0);
        assertEquals(0, asked.get());
    }

    @Test(timeout = 120_000)
    public void aSearchForAStandInGoesOnAfterItsTimeIsUp() throws InterruptedException {
        LocateResult nearest = IrisStructureLocator.locate(engine(spread()), CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        Set<String> asked = Set.of("minecraft:stronghold");
        CountDownLatch ground = new CountDownLatch(1);
        AtomicInteger looks = new AtomicInteger();
        Engine slow = engine(spread());
        when(slow.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            ground.await();
            looks.incrementAndGet();
            int x = call.getArgument(0);
            return near(nearest, x, call.getArgument(1)) ? 80 + 3 * x : 80;
        });
        Set<Thread> before = Thread.getAllStackTraces().keySet();

        assertNull(IrisStructureLocator.locateStandIn(slow, asked, 0, 0, 100, Long.MAX_VALUE, ANYWHERE, (structures, chunks) -> List.of(), 200));
        ground.countDown();
        for (Thread search : Thread.getAllStackTraces().keySet()) {
            if (!before.contains(search) && search.getName().equals("Iris Structure Search")) {
                search.join();
            }
        }

        assertTrue(looks.getAndSet(0) > 0);
        assertNotNull(standIn(slow, asked, 100, Long.MAX_VALUE, ANYWHERE));
        assertEquals("the next search knows all of it", 0, looks.get());
    }

    private static List<Integer> middle(LayoutPlan plan) {
        return List.of(Math.floorDiv(plan.bounds().minX() + plan.bounds().maxX(), 2), Math.floorDiv(plan.bounds().minZ() + plan.bounds().maxZ(), 2));
    }

    private static LayoutPlan planAt(Engine engine, String structure, StandIn found) {
        IrisStructurePlacement placement = StructurePlacementScope.startsAt(engine, found.chunkX(), found.chunkZ(),
                candidate -> candidate.getStructures().contains(structure)).getFirst();
        return IrisStructureLocator.resolvePlacement(engine, placement, found.chunkX(), found.chunkZ()).site().plan();
    }

    private static long chunkOf(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    private static List<Integer> origin(LocateResult site) {
        return List.of(site.originX(), site.originZ());
    }

    /** Level land before rivers, and one ground that an outline of the water shows and another that is generated. Returns where outlines were made. */
    private static List<Long> addOutlines(Engine engine, IntBinaryOperator outlined, IntBinaryOperator generated) {
        addNaturalLand(engine, (x, z) -> 80);
        ThreadLocal<Boolean> open = ThreadLocal.withInitial(() -> false);
        List<Long> opened = Collections.synchronizedList(new ArrayList<>());
        IrisComplex complex = engine.getComplex();
        when(complex.outlineWater(anyInt(), anyInt())).thenAnswer(call -> {
            opened.add(chunkOf(call.getArgument(0), call.getArgument(1)));
            open.set(true);
            return (HydrologyRuntime.OutlineScope) open::remove;
        });
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> (open.get() ? outlined : generated)
                .applyAsInt(call.getArgument(0), call.getArgument(1)));
        return opened;
    }

    private static void addNaturalLand(Engine engine, IntBinaryOperator land) {
        addComplex(engine, new IrisRegion());
        IrisComplex complex = engine.getComplex();
        when(complex.hasRivers()).thenReturn(true);
        when(complex.naturalTrueHeight(anyInt(), anyInt())).thenAnswer(call -> land.applyAsInt(call.getArgument(0), call.getArgument(1)));
    }

    @Test
    public void aCellThatAnOutlineOfTheRiversRefusesIsPassedOver() {
        LocateResult nearest = IrisStructureLocator.locate(engine(spread()), CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        Engine engine = engine(spread());
        int width = spread().getSpacing() * 16;
        List<Long> outlines = addOutlines(engine, (x, z) -> Math.abs(x - nearest.originX()) <= width && Math.abs(z - nearest.originZ()) <= width ? 80 + 3 * x : 80,
                (x, z) -> 80);

        LocateResult found = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        assertTrue(found.found());
        assertNotEquals(origin(nearest), origin(found));

        assertEquals(found, IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000));
        assertFalse(outlines.isEmpty());
        assertEquals("outlined again", new HashSet<>(outlines).size(), outlines.size());
    }

    /** Each look at another spot of the cell would plan rivers for an answer the cell gives at once. */
    @Test
    public void aSearchLooksAtACellWhereItStandsAndNotAtItsNearestSpot() {
        Engine engine = engine(spread().setSpacing(24).setSeparation(8));
        List<Long> outlines = addOutlines(engine, (x, z) -> 80, (x, z) -> 80);

        assertTrue(IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000).found());
        assertEquals(1, outlines.size());
    }

    @Test
    public void aCellThatDrawsAnotherStructureIsLeftForLast() {
        IrisStructurePlacement sites = spread().setSpacing(24).setSeparation(8).setStructures(new KList<>(CAMP, CAMP, CAMP, CIRCLE));
        for (int from = 0; from < 10; from++) {
            Engine engine = engine(sites);
            List<Long> outlines = addOutlines(engine, (x, z) -> 80, (x, z) -> 80);

            assertTrue(IrisStructureLocator.locate(engine, CIRCLE, from * 1_000, 0, 200, ANYWHERE, 60_000).found());
            assertFalse(outlines.isEmpty());
            for (long block : outlines) {
                assertEquals(CIRCLE, LayoutSiteIndex.of(engine).ofCell(sites, (int) (block >> 32) >> 4, (int) block >> 4));
            }
        }
    }

    @Test
    public void aSpotTheLandHasNoPlaceAtIsRuledOutWithoutPlanningTheOnesBefore() {
        IrisStructurePlacement circles = spread().setSpacing(24).setSeparation(8);
        Engine engine = engine(circles);
        addNaturalLand(engine, (x, z) -> Math.floorMod(x, 200) < 60 ? 80 + 3 * Math.floorMod(x, 200) : 80);
        AtomicInteger planned = new AtomicInteger();
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            planned.incrementAndGet();
            return 80;
        });
        long seed = engine.getSeedManager().getMantle();
        int ruledOut = 0;
        for (int[] chunk : chunks(30)) {
            if (StructurePlacementGrid.startsInChunk(circles, chunk[0], chunk[1], seed) && !IrisStructureLocator.standsBeforeRivers(engine, circles, chunk[0], chunk[1])
                    && !Arrays.equals(chunk, StructurePlacementGrid.firstSpot(circles, chunk[0], chunk[1], seed))) {
                assertFalse(LayoutSiteIndex.of(engine).mayTurnTo(circles, chunk[0], chunk[1]));
                ruledOut++;
            }
        }
        assertEquals(0, planned.get());
        assertTrue("spots " + ruledOut, ruledOut > 10);
    }

    @Test
    public void aStartThatAnOutlineRefusesIsFoundWhenNothingElseStands() {
        LocateResult nearest = IrisStructureLocator.locate(engine(spread()), CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        Engine engine = engine(spread());
        addOutlines(engine, (x, z) -> 80 + 3 * x, (x, z) -> near(nearest, x, z) ? 80 : 80 + 3 * x);

        assertEquals(origin(nearest), origin(IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 40, ANYWHERE, 60_000)));
    }

    @Test
    public void aStartThatIsRefusedIsNotLookedAtAgain() {
        Engine engine = engine(spread());
        AtomicInteger looks = new AtomicInteger();
        addOutlines(engine, (x, z) -> 80, (x, z) -> {
            looks.incrementAndGet();
            return 80 + 3 * x;
        });

        assertFalse(IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 20, ANYWHERE, 60_000).found());
        int before = looks.getAndSet(0);
        assertFalse(IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 20, ANYWHERE, 60_000).found());
        assertTrue(before > 0);
        assertEquals(0, looks.get());
    }

    @Test
    public void sitesThatStandNeverOverlapWhicheverIsAskedForFirst() {
        IrisStructurePlacement crowded = everywhere(0.4);
        List<int[]> chunks = chunks();
        Set<String> forwards = new HashSet<>();
        List<LayoutSite> standing = standing(engine(crowded), chunks, forwards);
        Collections.reverse(chunks);
        Set<String> backwards = new HashSet<>();
        standing(engine(crowded), chunks, backwards);

        assertEquals(forwards, backwards);
        assertApart(standing);
    }

    @Test
    public void sitesKeepAsFarFromEachOtherAsBothAskFor() {
        IrisStructurePlacement circles = everywhere(0.1);
        IrisStructurePlacement camps = everywhere(0.02).setStructures(new KList<>(CAMP));
        Engine engine = engine(circles, camps);
        engine.getData().load(IrisStructure.class, CIRCLE, false).getLayout().setApart(60);
        engine.getData().load(IrisStructure.class, CAMP, false).getLayout().setApart(90);
        List<IrisStructureLocator.Start> spread = starts(engine);

        assertEquals("both kinds stand", 2, spread.stream().map(IrisStructureLocator.Start::key).distinct().count());
        for (IrisStructureLocator.Start site : spread) {
            for (IrisStructureLocator.Start other : spread) {
                int apart = site.key().equals(CAMP) && other.key().equals(CAMP) ? 90 : 60;
                assertTrue(site.x() + "," + site.z() + " and " + other.x() + "," + other.z(), site == other || away(site, other) >= apart);
            }
        }
    }

    @Test
    public void aSiteThatGivesWayKeepsNobodyAway() {
        Engine engine = engine(everywhere(0.15));
        List<IrisStructureLocator.Start> crowded = starts(engine);
        when(engine.getCacheID()).thenReturn(8);
        engine.getData().load(IrisStructure.class, CIRCLE, false).getLayout().setApart(60);
        List<IrisStructureLocator.Start> spread = starts(engine);

        assertTrue(spread.size() + " of " + crowded.size(), spread.size() < crowded.size());
        for (IrisStructureLocator.Start site : crowded) {
            boolean onEdge = Math.max(Math.abs(site.x()), Math.abs(site.z())) > WIDE_AREA * 16 - 60;
            assertTrue(site.x() + "," + site.z() + " gave way to nobody", onEdge || spread.stream().anyMatch(other -> away(site, other) < 60));
        }
    }

    /** Rivals are ruled out as early as they can be, which leaves the same sites standing. */
    @Test
    public void theSameSitesStandAmongManyRivals() {
        IrisStructurePlacement either = everywhere(0.2).setStructures(new KList<>(CIRCLE, CAMP));
        Engine engine = engine(either, everywhere(0.1), everywhere(0.04).setStructures(new KList<>(CAMP)));
        String crowded = described(starts(engine));
        when(engine.getCacheID()).thenReturn(8);
        engine.getData().load(IrisStructure.class, CIRCLE, false).getLayout().setApart(40);
        engine.getData().load(IrisStructure.class, CAMP, false).getLayout().setApart(70);

        assertEquals(CROWDED, crowded);
        assertEquals(APART, described(starts(engine)));
    }

    @Test
    public void whatAPlacementDrawsIsWhatItStarts() {
        IrisStructurePlacement land = everywhere(1).setStructures(new KList<>(CIRCLE, CAMP));
        IrisStructurePlacement deep = everywhere(1).setStructures(new KList<>(CIRCLE, CAMP)).setAnchor(IrisStructureAnchorMode.HEIGHT_BAND).setMinHeight(-40).setMaxHeight(20);
        Engine engine = engine(land, deep);
        for (IrisStructurePlacement placement : List.of(land, deep)) {
            Set<String> found = new HashSet<>();
            for (int[] chunk : chunks()) {
                IrisStructureLocator.Drawn drawn = IrisStructureLocator.drawn(engine, placement, chunk[0], chunk[1]);
                IrisStructureLocator.Start start = IrisStructureLocator.start(engine, placement, chunk[0], chunk[1]);
                assertEquals(List.of(start.structure(), start.x(), start.z()), List.of(drawn.structure(), drawn.x(), drawn.z()));
                found.add(start.key());
            }
            assertEquals(Set.of(CIRCLE, CAMP), found);
        }
    }

    @Test
    public void aLargerSiteThatIsInNobodysWayIsNotPlanned() {
        IrisStructurePlacement circles = spread().setSpacing(90).setSeparation(40);
        IrisStructurePlacement camps = everywhere(0.005).setStructures(new KList<>(CAMP));
        Engine engine = engine(circles, camps);
        engine.getData().load(IrisStructure.class, CIRCLE, false).getLayout().setApart(600);
        long seed = engine.getSeedManager().getMantle();
        List<int[]> asked = new ArrayList<>();
        addNaturalLand(engine, (x, z) -> {
            asked.add(new int[]{x, z});
            return 80;
        });
        int circleReach = 2 * 16;
        int campReach = 3 * 16;
        int standing = 0;
        for (int[] chunk : chunks(120)) {
            asked.clear();
            if (!Arrays.equals(chunk, StructurePlacementGrid.firstSpot(circles, chunk[0], chunk[1], seed))) {
                continue;
            }
            standing += IrisStructureLocator.resolvePlacement(engine, circles, chunk[0], chunk[1]) == null ? 0 : 1;
            IrisStructureLocator.Start start = IrisStructureLocator.start(engine, circles, chunk[0], chunk[1]);
            for (int[] column : asked) {
                // A camp in its way may itself have to make way for another.
                assertTrue("a camp that keeps no distance was planned at " + column[0] + "," + column[1] + " for " + start.x() + "," + start.z(),
                        Math.max(Math.abs(column[0] - start.x()), Math.abs(column[1] - start.z())) <= circleReach + 6 * campReach);
            }
        }
        assertTrue("circles " + standing, standing > 2);
    }

    @Test
    public void aLargerSiteThatKeepsClearIsNotAskedWhetherItStands() {
        IrisStructurePlacement circles = everywhere(0.02);
        IrisStructurePlacement camps = everywhere(0.05).setStructures(new KList<>(CAMP));
        Engine alone = engine(circles, camps);
        Engine engine = engine(circles, camps);
        List<int[]> asked = new ArrayList<>();
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            asked.add(new int[]{call.getArgument(0), call.getArgument(1)});
            return alone.getHeight(call.getArgument(0), call.getArgument(1), true);
        });
        int reach = 2 * 16 + 2 * 3 * 16;
        int clear = 0;
        for (int[] chunk : chunks(32)) {
            LayoutPlan site = undisturbed(alone, circles, chunk[0], chunk[1]);
            if (site == null || hasOther(alone, site, chunk)) {
                continue;
            }
            clear++;
            asked.clear();
            when(engine.getCacheID()).thenReturn(100 + clear);
            assertNotNull(IrisStructureLocator.resolvePlacement(engine, circles, chunk[0], chunk[1]));
            for (int[] column : asked) {
                int away = Math.max(Math.abs(column[0] - chunk[0] * 16 - 8), Math.abs(column[1] - chunk[1] * 16 - 8));
                assertTrue("planned at " + column[0] + "," + column[1] + " for " + Arrays.toString(chunk), away <= reach + 16);
            }
        }
        assertTrue("circles " + clear, clear > 5);
    }

    private static LayoutPlan undisturbed(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        IrisStructureLocator.Start start = IrisStructureLocator.start(engine, placement, chunkX, chunkZ);
        return start == null ? null : LayoutSiteIndex.of(engine).undisturbed(placement, chunkX, chunkZ, start);
    }

    /** Whether anything else could stand on or right beside the ground of the site that starts in the chunk. */
    private static boolean hasOther(Engine engine, LayoutPlan site, int[] chunk) {
        return engine.getDimension().getStructures().stream().anyMatch(placement -> chunks(8).stream().anyMatch(offset -> {
            boolean isItself = placement == engine.getDimension().getStructures().getFirst() && offset[0] == 0 && offset[1] == 0;
            LayoutPlan other = isItself ? null : undisturbed(engine, placement, chunk[0] + offset[0], chunk[1] + offset[1]);
            return other != null && other.bounds().intersects(site.bounds(), 16);
        }));
    }

    private static String described(List<IrisStructureLocator.Start> starts) {
        return starts.stream().map(start -> start.key() + " " + start.x() + " " + start.z()).collect(Collectors.joining(", "));
    }

    private static double away(IrisStructureLocator.Start site, IrisStructureLocator.Start other) {
        return Math.hypot(site.x() - other.x(), site.z() - other.z());
    }

    /** Where the sites that stand were started. */
    private static List<IrisStructureLocator.Start> starts(Engine engine) {
        List<IrisStructureLocator.Start> starts = new ArrayList<>();
        for (int[] chunk : chunks(WIDE_AREA)) {
            for (IrisStructurePlacement placement : engine.getDimension().getStructures()) {
                if (IrisStructureLocator.resolvePlacement(engine, placement, chunk[0], chunk[1]) != null) {
                    starts.add(IrisStructureLocator.start(engine, placement, chunk[0], chunk[1]));
                }
            }
        }
        return starts;
    }

    @Test
    public void regionsThatShareAGridKeepTheirOwnHeights() {
        IrisStructurePlacement below = everywhere(0.4).setPlacementId("circles").setMaxHeight(0);
        IrisStructurePlacement above = everywhere(0.4).setPlacementId("circles");
        IrisRegion here = new IrisRegion().setStructures(new KList<>(above));
        Engine engine = engine();
        addComplex(engine, here);
        when(engine.getDimension().getAllRegions(any())).thenReturn(new KList<>(new IrisRegion().setStructures(new KList<>(below)), here));

        assertApart(chunks().stream().map(chunk -> IrisStructureLocator.resolvePlacement(engine, above, chunk[0], chunk[1]))
                .filter(Objects::nonNull).map(ResolvedPlacement::site).toList());
    }

    private static void assertApart(List<LayoutSite> standing) {
        assertTrue("sites " + standing.size(), standing.size() > 3);
        for (int index = 0; index < standing.size(); index++) {
            for (LayoutSite other : standing.subList(index + 1, standing.size())) {
                assertFalse(standing.get(index).plan().bounds() + " and " + other.plan().bounds(), standing.get(index).overlaps(other));
            }
        }
    }

    private static void addComplex(Engine engine, IrisRegion region) {
        IrisComplex complex = mock(IrisComplex.class, withSettings().stubOnly());
        when(complex.getRegionStream()).thenReturn(constant(region));
        when(complex.getWaterHeadStream()).thenReturn(constant(0D));
        when(complex.getWaterRoleStream()).thenReturn(constant(WaterRole.NONE));
        when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
        when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
        when(engine.getComplex()).thenReturn(complex);
    }

    private static <T> ProceduralStream<T> constant(T value) {
        return ProceduralStream.of((x, z) -> value, Interpolated.of(ignored -> 0D, ignored -> value));
    }

    @Test
    public void aLargerSiteIsNotDrivenOffByASmallerOne() {
        IrisStructurePlacement large = everywhere(0.1).setStructures(new KList<>(CAMP));
        List<int[]> chunks = chunks();
        Set<String> alone = new HashSet<>();
        standing(engine(large), chunks, alone);
        Set<String> crowded = new HashSet<>();
        Engine engine = engine(large, everywhere(0.6));
        standing(engine, chunks, crowded);

        assertTrue("sites " + alone.size(), alone.size() > 1);
        assertEquals(alone, crowded);
        assertTrue(chunks.stream().map(chunk -> IrisStructureLocator.resolvePlacement(engine, engine.getDimension().getStructures().getLast(), chunk[0], chunk[1])).anyMatch(Objects::nonNull));
    }

    @Test
    public void aNativeStructureKeepsItsGround() {
        Engine engine = engine(everywhere(1));
        when(engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(new KList<>(
                new NativeStructureVolume("minecraft:village_plains", -400, 60, -400, 400, 90, 400, null)));

        for (int[] chunk : chunks().subList(0, 4)) {
            assertNull(resolve(engine, chunk[0], chunk[1]));
        }
        assertFalse(IrisStructureLocator.startsInChunk(engine, CIRCLE, 0, 0));
    }

    /** Its box reaches down to its lowest foundation, but what lies under the ground of its highest end is still not in its way. */
    /** Until a world is ready its native structures are not asked for, and a site judged then may stand on one. */
    @Test
    public void aSiteIsJudgedAgainOnceNativeStructuresCanBeAskedFor() {
        Engine engine = engine(everywhere(1));
        int[] chunk = standingChunk(engine);
        when(engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(new KList<>(
                new NativeStructureVolume("minecraft:village_plains", -400, 60, -400, 400, 90, 400, null)));
        assertNotNull(resolve(engine, chunk[0], chunk[1]));

        IrisStructureLocator.invalidate(engine);

        assertNull(resolve(engine, chunk[0], chunk[1]));
    }

    private static int[] standingChunk(Engine engine) {
        return chunks().stream().filter(chunk -> resolve(engine, chunk[0], chunk[1]) != null).findFirst().orElseThrow();
    }

    @Test
    public void aNativeStructureDeepUnderASiteLeavesItStanding() {
        LayoutPlan plan = firstOf(engineOnASlope()).site().plan();
        int x = highest(plan).x();
        int z = highest(plan).z();
        int top = plan.ground().at(x, z).y();
        assertTrue("the site rises " + (top - plan.minY()), top - plan.minY() > 10);

        assertEquals(plan.pieces(), firstOf(engineOnASlope(new NativeStructureVolume("minecraft:mineshaft_mesa", x, plan.minY() - 4, z, x, plan.minY(), z, null))).site().plan().pieces());
        assertNotEquals(plan.pieces(), firstOf(engineOnASlope(new NativeStructureVolume("minecraft:mineshaft_mesa", x, plan.minY() - 4, z, x, top - 3, z, null))).site().plan().pieces());
    }

    private static WallCorner highest(LayoutPlan plan) {
        long[] highest = {0, Integer.MIN_VALUE};
        plan.ground().forEach((key, column) -> {
            if (column.y() > highest[1]) {
                highest[0] = key;
                highest[1] = column.y();
            }
        });
        return new WallCorner(GroundWorks.x(highest[0]), GroundWorks.z(highest[0]));
    }

    private static Engine engineOnASlope(NativeStructureVolume... volumes) {
        IrisStructurePlacement camps = everywhere(1);
        camps.getStructures().set(0, CAMP);
        Engine engine = engine(camps);
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> 134 + Math.floorDiv(call.<Integer>getArgument(0), 3));
        when(engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(new KList<>(volumes));
        return engine;
    }

    /** Minecraft's own features are generated after the sites. */
    @Test
    public void importedFeaturesKeepOffASite() {
        Engine engine = withFeatures(engine(spread()));
        LayoutPlan plan = firstOf(engine, chunks(WIDE_AREA)).site().plan();
        LayoutBounds bounds = plan.bounds();
        List<LayoutSite> sites = standing(engine(spread()), chunks(2 * WIDE_AREA), new HashSet<>());
        ImportedFeaturePolicy policy = new ImportedFeaturePolicy(engine);

        for (int chunkX = (bounds.minX() >> 4) - 2; chunkX <= (bounds.maxX() >> 4) + 2; chunkX++) {
            for (int chunkZ = (bounds.minZ() >> 4) - 2; chunkZ <= (bounds.maxZ() >> 4) + 2; chunkZ++) {
                NativeImportedFeaturePolicy.Placement placement = policy.placement(chunkX, chunkZ);
                boolean near = isBesideOneOf(sites, chunkX, chunkZ);
                String at = chunkX + "," + chunkZ;
                assertEquals("a pool cut off at the edge of a site, or refused far from it, at " + at, !near, placement.runsStep().test(IrisDecorationStep.LAKES.ordinal()));
                assertEquals(!near, placement.runsStep().test(IrisDecorationStep.FLUID_SPRINGS.ordinal()));
                assertTrue(placement.runsStep().test(IrisDecorationStep.UNDERGROUND_ORES.ordinal()));
                assertTrue(placement.runsStep().test(IrisDecorationStep.VEGETAL_DECORATION.ordinal()));
                assertEquals("the guard costs time at " + at, near, placement.guarded());
            }
        }
        NativeImportedFeaturePolicy.Placement placement = policy.placement(bounds.minX() >> 4, bounds.minZ() >> 4);
        plan.ground().forEach((key, column) -> assertTrue(placement.protectedPosition().test(GroundWorks.x(key), column.y(), GroundWorks.z(key))));
        assertFalse("under the site", placement.protectedPosition().test(bounds.minX(), plan.minY() - 1, bounds.minZ()));
        assertFalse("beside the site", placement.protectedPosition().test(bounds.maxX() + 1, plan.minY(), bounds.minZ()));
    }

    /** Minecraft's structures are generated after the sites too, and shape the land for blocks around themselves. */
    @Test
    public void nativeStructuresLeaveTheBlocksAndTheAirOfASiteAlone() {
        Engine engine = withFeatures(engine(spread()));
        when(engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(NativeStructureVolume.NONE);
        LayoutPlan plan = firstOf(engine, chunks(WIDE_AREA)).site().plan();
        NativeBlockPositionPredicate taken = GenerationWritePolicy.structurePositions(engine);

        for (int x = plan.bounds().minX(); x <= plan.bounds().maxX(); x++) {
            for (int z = plan.bounds().minZ(); z <= plan.bounds().maxZ(); z++) {
                assertTrue(taken.test(x, plan.minY(), z));
                assertTrue(taken.test(x, plan.maxY(), z));
                assertFalse("under the site", taken.test(x, plan.minY() - 1, z));
                assertFalse("over the site", taken.test(x, plan.maxY() + 1, z));
            }
        }
        assertFalse("beside the site", taken.test(plan.bounds().maxX() + 1, plan.minY(), plan.bounds().minZ()));
    }

    @Test
    public void aNativeStructureDeepUnderASiteIsNotCutOff() {
        LayoutPlan plan = firstOf(engineOnASlope()).site().plan();
        WallCorner highest = highest(plan);
        NativeStructureVolume mine = new NativeStructureVolume("minecraft:mineshaft_mesa", highest.x(), plan.minY() - 4, highest.z(), highest.x(), plan.minY(), highest.z(), null);
        NativeBlockPositionPredicate taken = GenerationWritePolicy.structurePositions(withFeatures(engineOnASlope(mine)));

        assertFalse("the mine", taken.test(highest.x(), plan.minY(), highest.z()));
        assertTrue("the ground over it", taken.test(highest.x(), plan.ground().at(highest.x(), highest.z()).y(), highest.z()));
        assertTrue("the rock beside it", taken.test(highest.x() - 1, plan.minY(), highest.z()));
    }

    private static boolean isBesideOneOf(List<LayoutSite> sites, int chunkX, int chunkZ) {
        return sites.stream().map(site -> site.plan().bounds())
                .anyMatch(bounds -> chunkX >= (bounds.minX() >> 4) - 1 && chunkX <= (bounds.maxX() >> 4) + 1
                        && chunkZ >= (bounds.minZ() >> 4) - 1 && chunkZ <= (bounds.maxZ() >> 4) + 1);
    }

    @Test
    public void importedFeaturesKeepOffTheSameSitesInAnyOrder() {
        List<int[]> chunks = chunks();
        List<String> forwards = chunksNearASite(withFeatures(engine(everywhere(0.1))), chunks);
        List<String> backwards = chunksNearASite(withFeatures(engine(everywhere(0.1))), chunks.reversed());

        assertFalse(forwards.isEmpty());
        assertTrue(forwards.size() < chunks.size());
        assertEquals(forwards, backwards.reversed());
    }

    private static List<String> chunksNearASite(Engine engine, List<int[]> chunks) {
        ImportedFeaturePolicy policy = new ImportedFeaturePolicy(engine);
        List<String> near = new ArrayList<>();
        for (int[] chunk : chunks) {
            if (!policy.placement(chunk[0], chunk[1]).runsStep().test(IrisDecorationStep.LAKES.ordinal())) {
                near.add(chunk[0] + "," + chunk[1]);
            }
        }
        return near;
    }

    private static Engine withFeatures(Engine engine) {
        IrisDimension dimension = engine.getDimension();
        IrisStaticObjectLayer none = IrisStaticObjectLayer.compile(new IrisDimension(), engine.getData());
        when(dimension.getStaticObjectLayer(any())).thenReturn(none);
        when(dimension.getLandmarks()).thenReturn(new KList<>());
        return engine;
    }

    @Test
    public void aStructureThatStartsNothingHereIsSkippedWithoutFailingTheChunk() {
        Engine lacksObjects = engine(everywhere(1));
        when(lacksObjects.getData().load(IrisObject.class, "stone", false)).thenReturn(null);
        assertNull(resolve(lacksObjects, 0, 0));

        Engine lacksKind = engine(everywhere(1));
        lacksKind.getData().load(IrisStructure.class, CIRCLE, false).setLayout(new IrisStructureLayout());
        assertNull(resolve(lacksKind, 0, 0));
    }

    @Test
    public void aHotloadPlansAgain() {
        Engine engine = engine(everywhere(1));
        ResolvedPlacement before = firstOf(engine);
        assertSame("a site is planned once", before.site(), firstOf(engine).site());

        engine.getData().load(IrisStructure.class, CIRCLE, false).getLayout().getSite().setCount(ProceduralValue.constant(5));
        when(engine.getCacheID()).thenReturn(8);

        assertEquals(5, firstOf(engine).site().plan().pieces().size());
    }

    @Test
    public void aSecondRuntimeLeavesThePlansOfTheFirstAlone() {
        IrisEngine engine = engine(IrisEngine.class, (x, z) -> false, new CountDownLatch(0), everywhere(1));
        List<IntConsumer> retirements = new ArrayList<>();
        doAnswer(call -> retirements.add(call.getArgument(0))).when(engine).addGenerationRuntimeRetirementListener(any());
        LayoutSite world = firstOf(engine).site();
        when(engine.getCacheID()).thenReturn(8);
        LayoutSite scratch = firstOf(engine).site();

        when(engine.getCacheID()).thenReturn(7);
        assertSame(world, firstOf(engine).site());
        when(engine.getCacheID()).thenReturn(8);
        assertSame(scratch, firstOf(engine).site());

        List.copyOf(retirements).forEach(listener -> listener.accept(8));
        assertNotSame("a runtime that is gone keeps no plans", scratch, firstOf(engine).site());
        when(engine.getCacheID()).thenReturn(7);
        assertSame(world, firstOf(engine).site());
    }

    private static ResolvedPlacement firstOf(Engine engine) {
        return firstOf(engine, chunks());
    }

    private static ResolvedPlacement firstOf(Engine engine, List<int[]> chunks) {
        for (int[] chunk : chunks) {
            ResolvedPlacement resolved = resolve(engine, chunk[0], chunk[1]);
            if (resolved != null) {
                return resolved;
            }
        }
        throw new AssertionError("no site stands");
    }

    private static List<LayoutSite> standing(Engine engine, List<int[]> chunks, Set<String> found) {
        List<LayoutSite> sites = new ArrayList<>();
        for (int[] chunk : chunks) {
            ResolvedPlacement resolved = resolve(engine, chunk[0], chunk[1]);
            if (resolved != null) {
                sites.add(resolved.site());
                found.add(chunk[0] + "," + chunk[1] + " " + resolved.site().plan().pieces());
            }
        }
        return sites;
    }

    private static List<int[]> chunks() {
        return chunks(AREA);
    }

    private static List<int[]> chunks(int area) {
        List<int[]> chunks = new ArrayList<>();
        for (int x = -area; x <= area; x++) {
            for (int z = -area; z <= area; z++) {
                chunks.add(new int[]{x, z});
            }
        }
        return chunks;
    }

    /** What the dimension's first placement generates in the chunk. */
    private static ResolvedPlacement resolve(Engine engine, int chunkX, int chunkZ) {
        List<IrisStructurePlacement> starts = StructurePlacementScope.startsAt(engine, chunkX, chunkZ, engine.getDimension().getStructures().getFirst()::equals);
        return starts.isEmpty() ? null : IrisStructureLocator.resolvePlacement(engine, starts.getFirst(), chunkX, chunkZ);
    }

    private static IrisStructurePlacement spread() {
        IrisStructurePlacement placement = new IrisStructurePlacement().setSpacing(9).setSeparation(3);
        placement.getStructures().add(CIRCLE);
        return placement;
    }

    private static IrisStructurePlacement everywhere(double density) {
        return spread().setDistribution(StructureDistribution.DENSITY).setDensity(density);
    }

    private static Engine engine(IrisStructurePlacement... placements) {
        return engine((x, z) -> false, new CountDownLatch(0), placements);
    }

    private static Engine engine(BiPredicate<Integer, Integer> waits, CountDownLatch ground, IrisStructurePlacement... placements) {
        return engine(Engine.class, waits, ground, placements);
    }

    /** An engine whose ground is only known once {@code ground} opens, wherever {@code waits} says so. */
    private static <T extends Engine> T engine(Class<T> kind, BiPredicate<Integer, Integer> waits, CountDownLatch ground, IrisStructurePlacement... placements) {
        IrisObject stone = new IrisObject(3, 5, 3);
        for (int y = 0; y < 5; y++) {
            stone.setUnsigned(1, y, 1, B.getState("minecraft:stone"));
        }
        IrisStructure circle = ring(CIRCLE, 2, 6);
        circle.getStandsInFor().add("minecraft:stronghold");
        IrisStructure camp = ring(CAMP, 3, 16);
        camp.getStandsInFor().addAll(List.of("minecraft:village_plains", "minecraft:village_desert"));
        IrisData data = MockPackData.stubOnly();
        when(data.load(IrisStructure.class, CIRCLE, false)).thenReturn(circle);
        when(data.load(IrisStructure.class, CAMP, false)).thenReturn(camp);
        when(data.load(IrisObject.class, "stone", false)).thenReturn(stone);
        IrisDimension dimension = mock(IrisDimension.class, withSettings().stubOnly());
        when(dimension.getStructures()).thenReturn(new KList<>(placements));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        T engine = mock(kind, withSettings().stubOnly());
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getSeedManager()).thenReturn(new SeedManager(77L));
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        when(engine.getCacheID()).thenReturn(7);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            int x = call.getArgument(0);
            int z = call.getArgument(1);
            if (waits.test(x, z)) {
                ground.await();
            }
            return 134 + (int) Math.round(3 * Math.sin(x / 13D) + 2 * Math.cos(z / 17D));
        });
        return engine;
    }

    private static IrisStructure ring(String key, int size, int stones) {
        IrisStructure ring = new IrisStructure().setMaxSizeChunks(size).setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout()
                .setPattern(SitePattern.RING).setCount(ProceduralValue.constant(stones))
                .setObjects(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("stone"))))));
        ring.setLoadKey(key);
        return ring;
    }
}
