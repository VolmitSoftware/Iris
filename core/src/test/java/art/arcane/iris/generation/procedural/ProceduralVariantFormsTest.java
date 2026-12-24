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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.procedural.part.PartOutline;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.structure.object.IrisObject;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Params, themes, choices and conditions make variants of one recipe differ in kind. */
public class ProceduralVariantFormsTest {
    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static final String TWO_POSTS = """
            {"variants":8,"params":[{"name":"tall","value":[6,20]},{"name":"half","value":{"param":"tall","times":0.5}}],
             "materials":[{"role":"rock","block":"minecraft:stone"}],
             "parts":[{"stem":{"length":{"param":"tall"}}},
                      {"offset":{"x":3},"stem":{"length":{"param":"half","plus":1}}}]}""";

    @Test
    public void aParamKeepsPartsOfOneVariantInProportion() {
        Set<Integer> heights = new HashSet<>();
        for (IrisObject variant : fixture.written(TWO_POSTS).variants()) {
            int tall = column(variant, 0);
            assertEquals(tall / 2.0 + 1, column(variant, 3), 1);
            heights.add(tall);
        }
        assertTrue("expected heights spread over the range, not " + heights, heights.size() >= 6);
    }

    @Test
    public void theHostsValueReplacesTheRollOfAParam() {
        ProceduralInputs inputs = new ProceduralInputs(Map.of("tall", 11D, "unheard", 3D), null, OptionalDouble.empty());
        IrisObject baked = fixture.written(TWO_POSTS).bake(inputs, 5).orElseThrow();
        assertEquals(11, column(baked, 0));
        assertEquals(6.5, column(baked, 3), 0.5);
    }

    @Test
    public void curvesAndRangesTakeParams() {
        IrisObject baked = fixture.written("""
                {"variants":1,"params":[{"name":"wide","value":3}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":[{"param":"wide"},{"param":"wide"}],"radius":2,"taper":[[0,{"param":"wide","times":0.5}],[1,0.1]]}}]}""")
                .variants().getFirst();
        assertEquals(3, baked.getH());
        assertEquals("radius 2 times 1.5", 7, baked.getW());
    }

    private static final String THEMED = """
            {"variants":3,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"top","block":"minecraft:dirt"}],
             "themes":[{"name":"red","materials":[{"role":"rock","block":"minecraft:red_sandstone"}]},
                       {"name":"dark","materials":[{"role":"rock","block":"minecraft:deepslate"}]},
                       {"name":"pale","materials":[{"role":"rock","block":"minecraft:calcite"}]}],
             "parts":[{"role":"rock","stem":{"length":4},"children":[{"role":"top","when":{"theme":"dark"},"blob":{"radius":0}}]}]}""";

    @Test
    public void aSmallPoolStillShowsEveryTheme() {
        Set<String> bases = new HashSet<>();
        for (IrisObject variant : fixture.written(THEMED).variants()) {
            Map<String, String> blocks = BakedBlocks.of(variant);
            String base = blocks.get("0,0,0");
            bases.add(base);
            assertEquals("a part for one theme on " + base, base.equals("minecraft:deepslate"), blocks.containsValue("minecraft:dirt"));
        }
        assertEquals(Set.of("minecraft:red_sandstone", "minecraft:deepslate", "minecraft:calcite"), bases);
    }

    @Test
    public void theHostsThemeReplacesTheRecipesOwn() {
        ProceduralTheme theme = new Gson().fromJson("""
                {"name":"village","materials":[{"role":"rock","block":"minecraft:oak_planks"}]}""", ProceduralTheme.class);
        IrisObject baked = fixture.written(THEMED).bake(new ProceduralInputs(Map.of(), theme, OptionalDouble.empty()), 9).orElseThrow();
        assertEquals(Set.of("minecraft:oak_planks"), new HashSet<>(BakedBlocks.of(baked).values()));
    }

    @Test
    public void everyAlternativeShowsInASmallPoolAndAnEmptyOneLeavesTheSpotFree() {
        ResolvedProceduralObject object = fixture.written("""
                {"variants":4,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"wood","block":"minecraft:oak_planks"}],
                 "parts":[{"stem":{"length":2}},
                          {"offset":{"x":4},"choose":[{"part":{"stem":{"length":5}}},{"part":{"role":"wood","blob":{"radius":1}}},{"weight":2,"part":{}}]}]}""");
        int stems = 0;
        int blobs = 0;
        int empty = 0;
        for (IrisObject variant : object.variants()) {
            int height = column(variant, 4);
            boolean wood = BakedBlocks.of(variant).containsValue("minecraft:oak_planks");
            stems += height == 5 ? 1 : 0;
            blobs += wood ? 1 : 0;
            empty += height == 0 && !wood ? 1 : 0;
        }
        assertEquals(List.of(1, 1, 2), List.of(stems, blobs, empty));
    }

    @Test
    public void aPoolOfMoreVariantsThanAlternativesLeavesNoneOut() {
        String alternatives = IntStream.rangeClosed(1, 12).mapToObj("{\"part\":{\"stem\":{\"length\":%d}}}"::formatted).collect(Collectors.joining(","));
        for (int seed = 0; seed < 40; seed++) {
            Set<Integer> heights = new TreeSet<>();
            for (IrisObject variant : fixture.written("""
                    {"variants":16,"seed":%d,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[{"choose":[%s]}]}""".formatted(seed, alternatives)).variants()) {
                heights.add(column(variant, 0));
            }
            assertEquals("seed " + seed + " shows " + heights, 12, heights.size());
        }
    }

    @Test
    public void aConditionOnAParamHoldsWithinItsBounds() {
        for (IrisObject variant : fixture.written("""
                {"variants":8,"params":[{"name":"tall","value":[4,12]}],"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"cap","block":"minecraft:snow_block"}],
                 "parts":[{"stem":{"length":{"param":"tall"}},"children":[{"when":{"param":"tall","min":8},"role":"cap","blob":{"radius":1}}]}]}""").variants()) {
            boolean capped = BakedBlocks.of(variant).containsValue("minecraft:snow_block");
            int stem = (int) BakedBlocks.of(variant).entrySet().stream().filter(block -> block.getKey().startsWith("0,") && block.getKey().endsWith(",0")).count();
            assertEquals("a stem of " + stem, stem >= 9, capped);
        }
    }

    @Test
    public void chanceDropsAPartWithEverythingOnIt() {
        String recipe = """
                {"variants":24,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"top","block":"minecraft:dirt"}],
                 "parts":[{"stem":{"length":3}},{"offset":{"x":3},"chance":%s,"stem":{"length":3},"children":[{"role":"top","blob":{"radius":0}}]}]}""";
        assertEquals(0, grown(recipe.formatted("0")));
        assertEquals(24, grown(recipe.formatted("1")));
        int half = grown(recipe.formatted("0.5"));
        assertTrue("half of 24 variants, not " + half, half > 5 && half < 19);
    }

    private long top(IrisObject variant) {
        return BakedBlocks.of(variant).values().stream().filter("minecraft:dirt"::equals).count();
    }

    private int grown(String recipe) {
        int grown = 0;
        for (IrisObject variant : fixture.written(recipe).variants()) {
            assertEquals("the top grows with its stem", column(variant, 3) > 0, top(variant) == 1);
            grown += top(variant) == 1 ? 1 : 0;
        }
        return grown;
    }

    @Test
    public void aGroupWithoutAShapeKeepsItsChildrenWhereItSits() {
        IrisObject variant = fixture.written("""
                {"variants":1,"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":6},"children":[{"at":0.5,"offset":{"x":2},"children":[{"stem":{"length":2,"pitch":90}}]},
                                                          {"children":[{"offset":{"z":1},"blob":{"radius":0}}]}]}]}""").variants().getFirst();
        Map<String, String> blocks = BakedBlocks.of(variant);
        assertTrue(blocks.toString(), blocks.containsKey("2,3,0") && blocks.containsKey("2,4,0"));
        assertTrue("a group with no spot of its own passes its parent on", blocks.containsKey("0,5,1"));
    }

    @Test
    public void theOutlineListsAlternativesAndTipsAndTracesNameThem() {
        ResolvedProceduralObject object = fixture.written("""
                {"variants":8,"params":[{"name":"tall","value":[3,6]}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"choose":[{"weight":3,"part":{"stem":{"length":{"param":"tall"}}}},{"part":{"colony":{"part":{"blob":{"radius":1}}}}}]}]}""");
        PartOutline.Node root = object.outline().roots().getFirst();
        assertEquals("One of 2", root.shape());
        assertEquals(List.of("Stem", "Colony"), root.children().stream().map(PartOutline.Node::shape).toList());
        assertEquals("75% · rock", root.children().getFirst().detail());
        assertEquals("Blob", root.children().getLast().children().getFirst().shape());
        assertEquals("parts[0].choose[1].part.colony.part", object.outline().pathOf(3));
        Set<String> sources = new HashSet<>();
        for (IrisObject variant : object.variants()) {
            assertFalse(object.parts(variant).isEmpty());
            object.parts(variant).values().forEach(part -> sources.add(object.outline().pathOf(part)));
        }
        assertEquals(Set.of("parts[0].choose[0].part", "parts[0].choose[1].part", "parts[0].choose[1].part.colony.part"), sources);
    }

    private static int column(IrisObject variant, int x) {
        return (int) BakedBlocks.of(variant).keySet().stream().filter(at -> at.startsWith(x + ",") && at.endsWith(",0")).count();
    }
}
