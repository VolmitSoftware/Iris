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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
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
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class StructureChoiceTest {
    private static final long SEED = new SeedManager(77L).getMantle();
    private static final int AREA = 200;
    /** By structure, for those that name their family themselves. */
    private static final Map<String, String> FAMILIES = new HashMap<>(Map.of("circle", "stones", "henge", "stones", "graves", "graves", "crypt", "graves",
            "arch", "ruins", "wall", "ruins"));

    @Test
    public void neighboursDoNotRepeatAFamily() {
        IrisStructurePlacement sites = spread("sites", 20, 6, "circle", "henge", "graves", "crypt", "arch", "wall", "camp", "cart", "tower", "well");
        List<Site> found = sites(engine(sites), sites);

        assertTrue("sites " + found.size(), found.size() > 300);
        assertEquals("every start gets a structure", starts(sites).size(), found.size());
        for (Site site : found) {
            assertTrue(site + " and " + nearest(site, found), site.away(nearest(site, found)) >= 20);
        }
        Map<String, Integer> kinds = new TreeMap<>();
        found.forEach(site -> kinds.merge(site.key(), 1, Integer::sum));
        assertEquals("every structure of the list is used " + kinds, 10, kinds.size());
    }

    @Test
    public void aShortListRepeatsAFamilyAsFarAwayAsItCan() {
        IrisStructurePlacement sites = spread("sites", 20, 6, "circle", "graves", "camp", "tower");
        List<Site> found = sites(engine(sites), sites);

        assertEquals("every start gets a structure", starts(sites).size(), found.size());
        long near = found.stream().filter(site -> site.away(nearest(site, found)) < 16).count();
        assertTrue(near + " of " + found.size() + " sites stand beside one of their family", near * 20 < found.size());
    }

    @Test
    public void aFamilyKeepsItsDistanceOverAllGrids() {
        IrisStructurePlacement towns = spread("towns", 30, 12, "graves", "circle");
        IrisStructurePlacement ruins = spread("ruins", 12, 5, "crypt", "henge", "arch", "camp", "cart", "tower", "well", "shrine", "hut", "ship", "mill", "statue",
                "cairn", "gallows", "cache", "bones");
        Engine engine = engine(towns, ruins);
        List<Site> small = sites(engine, ruins);
        List<Site> all = new ArrayList<>(small);
        all.addAll(sites(engine, towns));

        for (Site site : small) {
            assertTrue(site + " and " + nearest(site, all), site.away(nearest(site, all)) >= 24);
        }
    }

    /** The number of sites does not depend on how many families a pack has. */
    @Test
    public void aStartWithOneStructureKeepsIt() {
        IrisStructurePlacement towns = spread("towns", 30, 12, "graves");
        IrisStructurePlacement tombs = spread("tombs", 16, 10, "crypt");
        Engine engine = engine(towns, tombs);

        assertEquals(starts(towns).size(), sites(engine, towns).size());
        assertEquals(starts(tombs).size(), sites(engine, tombs).size());
    }

    @Test
    public void theAnswerIsTheSameInWhateverOrderItIsAsked() {
        IrisStructurePlacement towns = spread("towns", 30, 12, "graves", "circle", "camp");
        IrisStructurePlacement sites = spread("sites", 14, 5, "crypt", "henge", "arch", "camp");
        IrisStructurePlacement carts = spread("carts", 0, 0, "cart", "wall", "circle").setDistribution(StructureDistribution.DENSITY).setDensity(0.01);
        IrisStructurePlacement rings = spread("rings", 0, 0, "well", "wall", "graves").setDistribution(StructureDistribution.CONCENTRIC_RINGS).setRingDistance(20);
        List<IrisStructurePlacement> placements = List.of(towns, sites, carts, rings);
        Engine forwards = engine(towns, sites, carts, rings);
        Engine shuffled = engine(rings, carts, sites, towns);
        List<Object[]> asked = new ArrayList<>();
        placements.forEach(placement -> starts(placement).forEach(chunk -> asked.add(new Object[]{placement, chunk})));
        List<String> first = asked.stream().map(start -> chosen(forwards, start)).toList();
        List<Integer> order = new ArrayList<>();
        for (int index = 0; index < asked.size(); index++) {
            order.add(index);
        }
        Collections.shuffle(order, new Random(3));

        assertTrue(new HashSet<>(first).size() > 6);
        for (int index : order) {
            assertEquals(first.get(index), chosen(shuffled, asked.get(index)));
        }
        assertEquals("a far start alone", first.getLast(), chosen(engine(sites, towns, rings, carts), asked.getLast()));
    }

    @Test
    public void aStructureWithoutAFamilyKeepsAwayFromItself() {
        IrisStructurePlacement sites = spread("sites", 20, 6, "a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        List<Site> found = sites(engine(sites), sites);
        for (Site site : found) {
            assertTrue(site.away(nearest(site, found)) >= 20);
        }
    }

    /** A new file joins the family of its folder, unless it names another. */
    @Test
    public void aFolderIsTheFamilyOfItsFiles() {
        IrisStructurePlacement sites = spread("sites", 20, 6, "pack/hamlet/plains", "pack/hamlet/croft", "pack/mill/old", "pack/camp/lone", "pack/cart/broken",
                "pack/graves/old", "pack/cairn/grey", "pack/well/old", "pack/tower/fallen", "pack/statue/toppled");
        IrisStructurePlacement towns = spread("towns", 120, 40, "pack/town/crooked");
        FAMILIES.put("pack/town/crooked", "hamlet");
        Engine engine = engine(sites, towns);
        List<Site> found = sites(engine, sites);
        List<Site> hamlets = new ArrayList<>(sites(engine, towns));
        found.stream().filter(site -> site.key().startsWith("pack/hamlet/")).forEach(hamlets::add);

        assertEquals("the folder is the family", 2, found.stream().map(Site::key).filter(key -> key.startsWith("pack/hamlet/")).distinct().count());
        for (Site site : found) {
            assertTrue(site.toString(), !site.key().startsWith("pack/hamlet/") || hamlets.stream().allMatch(other -> other == site || other.away(site) >= 20));
        }
    }

    /** Regions with lists of their own on one grid, as the packs have them. */
    @Test
    public void aBorderBetweenRegionsKeepsTheFamiliesApart() {
        IrisStructurePlacement west = spread("sites", 20, 6, "circle", "graves", "camp", "cart", "tower", "well", "arch");
        IrisStructurePlacement east = spread("sites", 20, 6, "henge", "crypt", "camp", "wall", "shrine", "hut", "ship");
        IrisRegion left = new IrisRegion().setStructures(new KList<>(west));
        IrisRegion right = new IrisRegion().setStructures(new KList<>(east));
        Engine engine = engine();
        addRegions(engine, left, right);
        List<Site> found = new ArrayList<>();
        for (int[] chunk : starts(west)) {
            IrisStructurePlacement placement = chunk[0] < 0 ? west : east;
            String key = LayoutSiteIndex.of(engine).chosen(placement, chunk[0], chunk[1]);
            assertTrue(placement.getStructures().contains(key));
            found.add(new Site(key, family(key), chunk[0], chunk[1]));
        }
        for (Site site : found) {
            assertTrue(site + " and " + nearest(site, found), site.away(nearest(site, found)) >= 14);
        }
    }

    /** Nothing stands in the sea, so nothing makes way for it. */
    @Test
    public void aStartInTheSeaDoesNotCount() {
        IrisStructurePlacement towns = spread("towns", 30, 12, "graves");
        IrisStructurePlacement tombs = spread("tombs", 31, 12, "crypt", "arch");
        Engine engine = engine(towns, tombs);
        Engine alone = engine(tombs);
        IrisBiome sea = new IrisBiome().setInferredType(InferredType.SEA);
        IrisBiome land = new IrisBiome().setInferredType(InferredType.LAND);
        when(engine.getAllBiomes()).thenReturn(null);
        addRegions(engine, new IrisRegion(), new IrisRegion());
        when(engine.getComplex().getTrueBiomeStream()).thenReturn(constant(land));
        when(engine.getComplex().naturalSurfaceBiome(anyInt(), anyInt())).thenAnswer(call -> {
            int[] chunk = {call.<Integer>getArgument(0) >> 4, call.<Integer>getArgument(1) >> 4};
            return Arrays.equals(chunk, StructurePlacementGrid.firstSpot(towns, chunk[0], chunk[1], SEED)) ? sea : land;
        });

        List<Site> found = sites(engine, tombs);
        for (Site site : found) {
            assertEquals("crypts and arches take turns as if no town stood there", chosen(alone, new Object[]{tombs, new int[]{site.x(), site.z()}}), site.key());
        }
    }

    /** The land around the first spots may refuse what the cell draws, so its last ones try something else, one of the same family first. */
    @Test
    public void theLastSpotsOfACellTryTwoOthers() {
        IrisStructurePlacement sites = spread("sites", 20, 6, "circle", "henge", "graves", "crypt", "arch", "wall", "camp", "cart", "tower", "well");
        IrisStructurePlacement camps = spread("camps", 30, 12, "camp");
        Engine engine = engine(sites, camps);
        LayoutSiteIndex index = LayoutSiteIndex.of(engine);
        List<Site> all = sites(engine, sites);
        all.addAll(sites(engine, camps));
        int siblings = 0;
        int others = 0;
        int repeated = 0;
        for (int[] first : starts(sites)) {
            String key = index.chosen(sites, first[0], first[1]);
            List<String> tried = new ArrayList<>();
            for (int[] spot : StructurePlacementGrid.spots(sites, first[0], first[1], SEED)) {
                assertTrue(index.isOpen(sites, spot[0], spot[1]));
                assertEquals(key, index.ofCell(sites, spot[0], spot[1]));
                String drawn = index.chosen(sites, spot[0], spot[1]);
                if (tried.isEmpty() || !tried.getLast().equals(drawn)) {
                    tried.add(drawn);
                }
            }
            assertEquals(key, tried.getFirst());
            assertTrue("two other structures at most " + tried, tried.size() <= 3);
            assertEquals("none is tried twice " + tried, tried.size(), new HashSet<>(tried).size());
            repeated += 3 - tried.size();
            boolean hasSibling = sites.getStructures().stream().filter(listed -> family(listed).equals(family(key))).count() > 1;
            for (String other : tried.subList(1, tried.size())) {
                if (hasSibling && other.equals(tried.get(1))) {
                    assertEquals("the other one of its family", family(key), family(other));
                    siblings++;
                } else {
                    Site site = new Site(other, family(other), first[0], first[1]);
                    assertTrue(site + " and " + nearest(site, all), site.away(nearest(site, all)) >= 20 - 1e-9);
                    others++;
                }
            }
        }
        assertTrue(siblings + " siblings, " + others + " others, " + repeated + " not found", siblings > 100 && others > 100 && repeated < others / 2);
    }

    @Test
    public void aCellWithOneStructureTriesItEverywhere() {
        IrisStructurePlacement towns = spread("towns", 30, 12, "graves");
        Engine engine = engine(towns);
        for (int[] first : starts(towns)) {
            for (int[] spot : StructurePlacementGrid.spots(towns, first[0], first[1], SEED)) {
                assertEquals("graves", LayoutSiteIndex.of(engine).chosen(towns, spot[0], spot[1]));
            }
        }
    }

    /** What a cell draws belongs where its first spot is. */
    @Test
    public void aCellTakesNoSpotForWhatBelongsInAnotherLand() {
        IrisStructurePlacement west = spread("sites", 20, 6, "circle", "graves");
        IrisStructurePlacement east = spread("sites", 20, 6, "henge", "crypt");
        Engine engine = engine();
        addRegions(engine, new IrisRegion().setStructures(new KList<>(west)), new IrisRegion().setStructures(new KList<>(east)));
        for (int[] first : starts(west)) {
            for (int[] spot : StructurePlacementGrid.spots(west, first[0], first[1], SEED).subList(1, 6)) {
                assertEquals(first[0] < 0, LayoutSiteIndex.of(engine).isOpen(west, spot[0], spot[1]));
                assertEquals(first[0] >= 0, LayoutSiteIndex.of(engine).isOpen(east, spot[0], spot[1]));
            }
        }
    }

    /** At a border the cell still gets what it draws, where the other land has that as well. */
    @Test
    public void aCellTakesASpotInAnotherLandThatHasItsStructureToo() {
        IrisStructurePlacement west = spread("sites", 20, 6, "circle", "graves");
        IrisStructurePlacement east = spread("sites", 20, 6, "circle", "crypt");
        Engine engine = engine();
        addRegions(engine, new IrisRegion().setStructures(new KList<>(west)), new IrisRegion().setStructures(new KList<>(east)));
        LayoutSiteIndex index = LayoutSiteIndex.of(engine);
        Set<String> drawn = new HashSet<>();
        for (int[] first : starts(west)) {
            if (first[0] >= 0) {
                continue;
            }
            String structure = index.chosen(west, first[0], first[1]);
            drawn.add(structure);
            for (int[] spot : StructurePlacementGrid.spots(west, first[0], first[1], SEED).subList(1, 6)) {
                assertEquals(structure.equals("circle"), index.isOpen(east, spot[0], spot[1]));
                if (structure.equals("circle")) {
                    assertEquals("circle", index.chosen(east, spot[0], spot[1]));
                }
            }
        }
        assertEquals(Set.of("circle", "graves"), drawn);
    }

    private static String chosen(Engine engine, Object[] start) {
        int[] chunk = (int[]) start[1];
        return LayoutSiteIndex.of(engine).chosen((IrisStructurePlacement) start[0], chunk[0], chunk[1]);
    }

    private static Site nearest(Site site, List<Site> sites) {
        Site nearest = new Site("", "", 1_000_000, 0);
        for (Site other : sites) {
            if (other != site && other.family().equals(site.family()) && site.away(other) < site.away(nearest)) {
                nearest = other;
            }
        }
        return nearest;
    }

    private static List<Site> sites(Engine engine, IrisStructurePlacement placement) {
        List<Site> sites = new ArrayList<>();
        for (int[] chunk : starts(placement)) {
            String key = LayoutSiteIndex.of(engine).chosen(placement, chunk[0], chunk[1]);
            sites.add(new Site(key, family(key), chunk[0], chunk[1]));
        }
        return sites;
    }

    private static List<int[]> starts(IrisStructurePlacement placement) {
        List<int[]> starts = new ArrayList<>();
        StructurePlacementGrid.forEachFirstSpot(placement, -AREA, -AREA, AREA, AREA, SEED, (x, z) -> starts.add(new int[]{x, z}));
        return starts;
    }

    private static String family(String key) {
        return FAMILIES.getOrDefault(key, key);
    }

    private static IrisStructurePlacement spread(String id, int spacing, int separation, String... structures) {
        return new IrisStructurePlacement().setPlacementId(id).setSpacing(spacing).setSeparation(separation).setStructures(new KList<>(structures));
    }

    private static Engine engine(IrisStructurePlacement... placements) {
        IrisData data = MockPackData.stubOnly();
        when(data.load(any(), any(), anyBoolean())).thenAnswer(call -> {
            String key = call.getArgument(1);
            IrisStructure structure = new IrisStructure().setFamily(FAMILIES.getOrDefault(key, ""));
            structure.setLoadKey(key);
            return structure;
        });
        IrisDimension dimension = mock(IrisDimension.class, withSettings().stubOnly());
        when(dimension.getStructures()).thenReturn(new KList<>(placements));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        when(engine.getData()).thenReturn(data);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getSeedManager()).thenReturn(new SeedManager(77L));
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        when(engine.getCacheID()).thenReturn(7);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        return engine;
    }

    /** The first region lies west of zero, the other one east of it. */
    private static void addRegions(Engine engine, IrisRegion west, IrisRegion east) {
        IrisComplex complex = mock(IrisComplex.class, withSettings().stubOnly());
        when(complex.getRegionStream()).thenReturn(ProceduralStream.of((x, z) -> x < 0 ? west : east, Interpolated.of(ignored -> 0D, ignored -> west)));
        when(complex.getCaveBiomeStream()).thenReturn(constant(null));
        when(engine.getDimension().getAllRegions(any())).thenReturn(new KList<>(west, east));
        when(engine.getComplex()).thenReturn(complex);
    }

    private static <T> ProceduralStream<T> constant(T value) {
        return ProceduralStream.of((x, z) -> value, Interpolated.of(ignored -> 0D, ignored -> value));
    }

    private record Site(String key, String family, int x, int z) {
        private double away(Site other) {
            return Math.hypot(x - other.x, z - other.z);
        }
    }
}
