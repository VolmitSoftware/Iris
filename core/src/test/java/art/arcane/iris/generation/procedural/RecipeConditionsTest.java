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

import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.pack.ProceduralObjectValidator;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectFixture;
import com.google.gson.Gson;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Settings that only count for some variants: what a ruin has and an intact building has not, and what a theme repaints. */
public class RecipeConditionsTest {
    private static final String INTACT = "\"when\":{\"decay\":{\"to\":0.2}}";
    private static final String RUINED = "\"when\":{\"decay\":{\"from\":0.3}}";
    private static final String STONE = "\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:stone\"},{\"role\":\"lamp\",\"block\":\"minecraft:glowstone\"},{\"role\":\"web\",\"block\":\"minecraft:cobweb\"}]";
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bind() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbind() {
        ProceduralFixture.unbind();
    }

    @Test
    public void partsAndDecorationsGrowOnlyAtTheirDecay() {
        String recipe = "{" + STONE + ",\"parts\":[{\"box\":{}},{\"role\":\"lamp\",\"offset\":{\"x\":4}," + INTACT + ",\"box\":{\"width\":1,\"depth\":1,\"height\":1}},"
                + "{\"role\":\"web\",\"offset\":{\"x\":-4}," + RUINED + ",\"box\":{\"width\":1,\"depth\":1,\"height\":1}}],\"wear\":{\"keep\":[\"wall\",\"lamp\",\"web\"]},"
                + "\"decorations\":[{\"at\":\"GROUND\",\"chance\":1,\"max\":1,\"block\":\"minecraft:chest\"," + INTACT + "},{\"at\":\"GROUND\",\"chance\":1,\"max\":1,\"block\":\"minecraft:spawner\"," + RUINED + "}]}";

        assertEquals(new TreeSet<>(List.of("minecraft:stone", "minecraft:glowstone", "minecraft:chest")), blocks(bake(recipe, 0)));
        assertEquals(new TreeSet<>(List.of("minecraft:stone", "minecraft:cobweb", "minecraft:spawner")), blocks(bake(recipe, 0.5)));
    }

    @Test
    public void aRuinKeepsTheBedAndLosesTheVillager() {
        String recipe = "{" + STONE + ",\"parts\":[{\"building\":{\"roomSize\":200,\"rooms\":[{\"furniture\":["
                + "{\"blocks\":[{\"fixture\":{\"block\":\"minecraft:barrel\",\"marker\":\"farmer\"," + INTACT + "}}]},"
                + "{\"blocks\":[{\"fixture\":{\"block\":\"minecraft:furnace\",\"marker\":\"zombie\"}}]," + RUINED + "}]}]}}],\"wear\":{\"keep\":[\"furniture\",\"wall\"]}}";

        IrisObject intact = bake(recipe, 0);
        assertEquals(List.of("farmer"), markers(intact));
        assertFalse(blocks(intact).contains("minecraft:furnace"));

        IrisObject ruined = bake(recipe, 0.35);
        assertEquals(List.of("zombie"), markers(ruined));
        assertTrue(blocks(ruined).contains("minecraft:barrel"));
    }

    @Test
    public void theRecipesOwnDecayCountsToo() {
        String recipe = "{" + STONE + ",\"parts\":[{\"box\":{}},{\"role\":\"web\",\"offset\":{\"x\":-4}," + RUINED + ",\"box\":{}}],\"wear\":{\"decay\":0.4,\"keep\":[\"wall\",\"web\"]}}";

        assertTrue(blocks(fixture.written(recipe).previewVariant(0).orElseThrow()).contains("minecraft:cobweb"));
        assertFalse(blocks(bake(recipe, 0)).contains("minecraft:cobweb"));
    }

    @Test
    public void aMaterialMayTakeAnotherOfTheThemes() {
        ProceduralTheme theme = new Gson().fromJson("{\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:oak_planks\"},{\"role\":\"masonry\",\"block\":\"minecraft:bricks\"}]}", ProceduralTheme.class);
        String parts = ",\"parts\":[{\"role\":\"wall\",\"box\":{}}]}";
        String house = "{\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:stone\"}]" + parts;
        String tower = "{\"materials\":[{\"role\":\"wall\",\"takes\":\"masonry\",\"block\":\"minecraft:stone\"}]" + parts;
        String odd = "{\"materials\":[{\"role\":\"wall\",\"takes\":\"glass\",\"block\":\"minecraft:stone\"}]" + parts;

        assertEquals(List.of("minecraft:oak_planks"), List.copyOf(blocks(bake(house, theme))));
        assertEquals(List.of("minecraft:bricks"), List.copyOf(blocks(bake(tower, theme))));
        assertEquals(List.of("minecraft:stone"), List.copyOf(blocks(bake(odd, theme))));
        assertEquals(List.of("minecraft:stone"), List.copyOf(blocks(bake(tower, 0))));
    }

    @Test
    public void aThemeSetsParamsUnlessTheHostDoes() {
        ProceduralTheme low = new Gson().fromJson("{\"params\":[{\"name\":\"tall\",\"value\":2},{\"name\":\"unused\",\"value\":9}],\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:bricks\"}]}", ProceduralTheme.class);
        ProceduralVariants tower = fixture.written("{\"params\":[{\"name\":\"tall\",\"whole\":true,\"value\":6}]," + STONE + ",\"parts\":[{\"box\":{\"height\":{\"param\":\"tall\"}}}]}");

        assertEquals(6, tower.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.empty()), 5).orElseThrow().getH());
        assertEquals(2, tower.bake(new ProceduralInputs(Map.of(), low, OptionalDouble.empty()), 5).orElseThrow().getH());
        assertEquals(4, tower.bake(new ProceduralInputs(Map.of("tall", 4D), low, OptionalDouble.empty()), 5).orElseThrow().getH());
    }

    @Test
    public void aBuildingDrawsOnlyRoofsWhoseConditionHolds() {
        ProceduralVariants house = fixture.written("{\"params\":[{\"name\":\"flat\",\"value\":0}]," + STONE + ",\"parts\":[{\"building\":{\"roofs\":["
                + "{\"shape\":\"HIP\",\"when\":{\"param\":\"flat\",\"max\":0}},{\"shape\":\"GABLE\",\"when\":{\"param\":\"flat\",\"max\":0}},{\"shape\":\"FLAT\",\"parapet\":0,\"when\":{\"param\":\"flat\",\"min\":1}}]}}]}");
        for (int seed = 0; seed < 12; seed++) {
            int pitched = house.bake(ProceduralInputs.NONE, seed).orElseThrow().getH();
            int flat = house.bake(new ProceduralInputs(Map.of("flat", 1D), null, OptionalDouble.empty()), seed).orElseThrow().getH();
            assertTrue("seed " + seed + ": " + pitched + " and " + flat, pitched > flat + 2);
        }
    }

    @Test
    public void aWholeParamGivesEverySizeOfItsRangeAndNothingBetween() {
        String recipe = "{\"variants\":64,\"params\":[{\"name\":\"width\",\"whole\":true,\"value\":[4,7]}]," + STONE
                + ",\"parts\":[{\"box\":{\"width\":{\"param\":\"width\"},\"depth\":1,\"height\":1}},{\"role\":\"lamp\",\"offset\":{\"y\":1,\"x\":{\"param\":\"width\",\"times\":0.5,\"plus\":-1}},\"box\":{\"width\":1,\"depth\":1,\"height\":1}}]}";
        TreeSet<Integer> widths = new TreeSet<>();
        for (int index = 0; index < 32; index++) {
            IrisObject row = fixture.written(recipe).previewVariant(index).orElseThrow();
            widths.add(row.getW());
            BlockWalk walk = new BlockWalk(row);
            int east = walk.blocks().keySet().stream().mapToInt(BlockWalk::x).max().orElseThrow();
            assertTrue(walk.blocks().entrySet().stream().anyMatch(block -> block.getValue().endsWith("glowstone") && BlockWalk.x(block.getKey()) == east));
        }

        assertEquals(new TreeSet<>(List.of(4, 5, 6, 7)), widths);
        assertEquals(6, fixture.written(recipe).bake(new ProceduralInputs(Map.of("width", 5.7), null, OptionalDouble.empty()), 5).orElseThrow().getW());
    }

    @Test
    public void aThemeChangesWhatGrowsOnARuin() {
        String recipe = "{" + STONE + ",\"parts\":[{\"box\":{}}],\"decorations\":[{\"at\":\"TOP\",\"chance\":1,\"takes\":\"moss\",\"block\":\"minecraft:moss_carpet\"}]}";

        assertEquals(new TreeSet<>(List.of("minecraft:stone", "minecraft:moss_carpet")), blocks(bake(recipe, 0)));
        assertEquals(new TreeSet<>(List.of("minecraft:stone", "minecraft:sand")), blocks(bake(recipe, moss("minecraft:sand"))));
        assertEquals(new TreeSet<>(List.of("minecraft:stone")), blocks(bake(recipe, moss("minecraft:air"))));
    }

    private static ProceduralTheme moss(String block) {
        return new Gson().fromJson("{\"materials\":[{\"role\":\"moss\",\"block\":\"" + block + "\"}]}", ProceduralTheme.class);
    }

    @Test
    public void aPartNamesASpotForItsHost() {
        IrisObject well = bake("{" + STONE + ",\"parts\":[{\"box\":{}},{\"offset\":{\"z\":4},\"anchor\":\"entrance\"}]}", 0);
        ObjectAnchor entrance = well.getDetails().anchor(ObjectAnchor.ENTRANCE);

        assertEquals(BlockFace.SOUTH, entrance.facing());
        assertEquals(well.getDetails().origin().getBlockZ() + 4, entrance.position().getBlockZ());
        assertEquals(well.getDetails().origin().getBlockY(), entrance.position().getBlockY());
    }

    @Test
    public void theValidatorChecksWhatConditionsName() {
        String parts = ",\"parts\":[{\"box\":{}}]";
        assertRefused("decorations[0].when: unknown param size", "{" + STONE + parts + ",\"decorations\":[{\"when\":{\"param\":\"size\"}}]}");
        assertRefused("wear.overgrowth[0].when: unknown theme snowy", "{" + STONE + parts + ",\"wear\":{\"overgrowth\":[{\"when\":{\"theme\":\"snowy\"}}]}}");
        assertRefused("themes[0]: unknown param flat", "{" + STONE + ",\"parts\":[{\"stem\":{}}],\"themes\":[{\"params\":[{\"name\":\"flat\"}],\"materials\":[{\"role\":\"wall\"}]}]}");
        assertRefused("parts[0].roof.when is for the roofs of a building; use the part's own when", "{" + STONE + ",\"parts\":[{\"roof\":{\"when\":{\"decay\":{\"to\":0.2}}}}]}");
        assertRefused("themes[0]: no material has the role masonry", "{" + STONE + ",\"parts\":[{\"stem\":{}}],\"themes\":[{\"materials\":[{\"role\":\"masonry\"}]}]}");
        ProceduralObjectValidator.validateRecipe(fixture.written("{" + STONE + parts + ",\"themes\":[{\"materials\":[{\"role\":\"masonry\"}]}]}").definition());
        ProceduralObjectValidator.validateRecipe(fixture.written("{\"materials\":[{\"role\":\"wall\",\"takes\":\"masonry\"}]" + parts + ",\"themes\":[{\"materials\":[{\"role\":\"masonry\"}]}]}").definition());
        ProceduralObjectValidator.validateRecipe(fixture.written("{" + STONE + ",\"parts\":[{\"box\":{}},{\"anchor\":\"entrance\"}]}").definition());
    }

    private static void assertRefused(String message, String recipe) {
        assertEquals(message, assertThrows(IllegalArgumentException.class,
                () -> ProceduralObjectValidator.validateRecipe(fixture.written(recipe).definition())).getMessage());
    }

    private static IrisObject bake(String recipe, double decay) {
        return fixture.written(recipe).bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), 5).orElseThrow();
    }

    private static IrisObject bake(String recipe, ProceduralTheme theme) {
        return fixture.written(recipe).bake(new ProceduralInputs(Map.of(), theme, OptionalDouble.empty()), 5).orElseThrow();
    }

    private static TreeSet<String> blocks(IrisObject object) {
        TreeSet<String> names = new TreeSet<>();
        object.getBlocks().forEach((position, state) -> {
            if (!state.isAir()) {
                names.add(state.materialKey());
            }
        });
        return names;
    }

    private static List<String> markers(IrisObject object) {
        return object.getDetails().fixtures().values().stream().map(ObjectFixture::marker).filter(Objects::nonNull).sorted().toList();
    }
}
