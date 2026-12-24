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
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.IrisLayoutPiece;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.SitePattern;
import art.arcane.iris.structure.nativegen.ImportedFeaturePolicy;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.placement.IrisStructureLocator.LocateResult;
import art.arcane.iris.structure.placement.IrisStructureLocator.ResolvedPlacement;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeaturePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;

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
    private static final String TOWER = "tower";
    private static final int AREA = 4;
    private static final int WIDE_AREA = 8;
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

    private static long chunkOf(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    private static List<Integer> origin(LocateResult site) {
        return List.of(site.originX(), site.originZ());
    }

    /** Level land before rivers, and one ground that an outline of the water shows and another that is generated. */
    private static AtomicInteger addOutlines(Engine engine, IntBinaryOperator outlined, IntBinaryOperator generated) {
        addNaturalLand(engine, (x, z) -> 80);
        ThreadLocal<Boolean> open = ThreadLocal.withInitial(() -> false);
        AtomicInteger opened = new AtomicInteger();
        IrisComplex complex = engine.getComplex();
        when(complex.outlineWater(anyInt(), anyInt())).thenAnswer(call -> {
            opened.incrementAndGet();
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
    public void aStartThatAnOutlineOfTheRiversRefusesIsPassedOver() {
        LocateResult nearest = IrisStructureLocator.locate(engine(spread()), CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        Engine engine = engine(spread());
        AtomicInteger outlines = addOutlines(engine, (x, z) -> near(nearest, x, z) ? 80 + 3 * x : 80, (x, z) -> 80);

        LocateResult found = IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000);
        assertTrue(found.found());
        assertNotEquals(origin(nearest), origin(found));

        int before = outlines.get();
        assertEquals(found, IrisStructureLocator.locate(engine, CIRCLE, 0, 0, 100, ANYWHERE, 60_000));
        assertEquals("outlined again", before, outlines.get());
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

    @Test
    public void aStructureOfPiecesLeavesTheGroundToAPlannedSite() {
        assertLeavesTheGround(new IrisStructureTerrain(), 0);
    }

    /** What it carves around itself would open the site beside it. */
    @Test
    public void aStructureThatCarvesKeepsThatOffAPlannedSiteToo() {
        for (StructureTerrainMode mode : List.of(StructureTerrainMode.FORCE_CARVE, StructureTerrainMode.BORE)) {
            assertLeavesTheGround(new IrisStructureTerrain().setMode(mode).setHorizontalPadding(6), 6);
        }
    }

    private static void assertLeavesTheGround(IrisStructureTerrain terrain, int padding) {
        IrisStructurePlacement camps = everywhere(0.05).setStructures(new KList<>(CAMP));
        IrisStructurePlacement towers = everywhere(1).setStructures(new KList<>(TOWER));
        towers.setTerrain(terrain);
        List<int[]> chunks = chunks();
        Set<String> alone = new HashSet<>();
        standing(engine(camps), chunks, alone);
        Engine engine = engine(camps, towers);
        addComplex(engine, new IrisRegion());

        List<PlacedStructurePiece> built = new ArrayList<>();
        for (int[] chunk : chunks) {
            ResolvedPlacement tower = IrisStructureLocator.resolvePlacement(engine, towers, chunk[0], chunk[1]);
            if (tower != null) {
                built.addAll(tower.pieces());
            }
        }
        Set<String> crowded = new HashSet<>();
        List<LayoutSite> sites = standing(engine, chunks, crowded);

        assertEquals("the sites stand as if there were no towers", alone, crowded);
        assertFalse(sites.isEmpty());
        assertFalse(built.isEmpty());
        for (PlacedStructurePiece tower : built) {
            LayoutBounds ground = new LayoutBounds(tower.getMinX(), tower.getMinZ(), tower.getMaxX(), tower.getMaxZ());
            for (LayoutSite site : sites) {
                assertFalse(ground + " and " + site.plan().bounds(), ground.intersects(site.plan().bounds(), padding));
            }
        }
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
        long[] highest = {0, Integer.MIN_VALUE};
        plan.ground().forEach((key, column) -> {
            if (column.y() > highest[1]) {
                highest[0] = key;
                highest[1] = column.y();
            }
        });
        int x = GroundWorks.x(highest[0]);
        int z = GroundWorks.z(highest[0]);
        assertTrue("the site rises " + (highest[1] - plan.minY()), highest[1] - plan.minY() > 10);

        assertEquals(plan.pieces(), firstOf(engineOnASlope(new NativeStructureVolume("minecraft:mineshaft_mesa", x, plan.minY() - 4, z, x, plan.minY(), z, null))).site().plan().pieces());
        assertNotEquals(plan.pieces(), firstOf(engineOnASlope(new NativeStructureVolume("minecraft:mineshaft_mesa", x, plan.minY() - 4, z, x, (int) highest[1] - 3, z, null))).site().plan().pieces());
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
        IrisStructure camp = ring(CAMP, 3, 16);
        IrisData data = MockPackData.stubOnly();
        addTower(data);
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

    /** A structure of one piece from a start pool. */
    private static void addTower(IrisData data) {
        IrisStructure tower = new IrisStructure().setMaxSizeChunks(2).setStartPool(TOWER);
        tower.setLoadKey(TOWER);
        when(data.load(IrisStructure.class, TOWER, false)).thenReturn(tower);
        when(data.load(IrisJigsawPool.class, TOWER, false)).thenReturn(new IrisJigsawPool().setPieces(new KList<>(new IrisJigsawPieceEntry().setPiece(TOWER))));
        when(data.load(IrisJigsawPiece.class, TOWER, false)).thenReturn(new IrisJigsawPiece().setObject(TOWER));
        when(data.load(IrisObject.class, TOWER, false)).thenReturn(new IrisObject(7, 9, 7));
    }

    private static IrisStructure ring(String key, int size, int stones) {
        IrisStructure ring = new IrisStructure().setMaxSizeChunks(size).setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout()
                .setPattern(SitePattern.RING).setCount(ProceduralValue.constant(stones))
                .setObjects(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("stone"))))));
        ring.setLoadKey(key);
        return ring;
    }
}
