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

import art.arcane.iris.generation.procedural.built.BuildingFootprint;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/**
 * Buildings in every stage of ruin and joined parts bake the same blocks, in the same order, as when these digests were
 * taken. A digest that changes means worlds get other ruins for recipes nobody edited.
 */
public class WornRecipesGoldenTest {
    private static final double[] DECAYS = {0, 0.15, 0.4, 0.75};
    private static final Map<String, String> DIGESTS = Map.ofEntries(
            Map.entry("branches", "59621f1cb99228f0"),
            Map.entry("building COURTYARD", "9af09d22f6556d4d"),
            Map.entry("building L", "d5cbe0aa3e3cdd81"),
            Map.entry("building OCTAGON", "dfecdb16ebf884af"),
            Map.entry("building RECTANGLE", "fd21df2b790a090c"),
            Map.entry("building ROUND", "a3ebc8f9194ffed4"),
            Map.entry("building T", "f7ad5cb30450a74a"),
            Map.entry("building U", "ddfb6590db5ce12b"),
            Map.entry("field", "d42819bc704f498f"),
            Map.entry("roofs with overgrowth", "46aa6dd2a96cfc17"),
            Map.entry("rough rock", "595188aa8d1ae611"),
            Map.entry("winding stem", "52fcc51d88ac343c")
    );

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static Map<String, String> recipes() {
        Map<String, String> recipes = new LinkedHashMap<>();
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            recipes.put("building " + footprint, BuildingWalkTest.recipe(footprint, 13, 11, 40 + footprint.ordinal()));
        }
        recipes.put("roofs with overgrowth", "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":13,\"depth\":11,\"storeys\":2,\"dormers\":0.5,"
                + "\"roofs\":[{\"shape\":\"GABLE\"},{\"shape\":\"HIP\"},{\"shape\":\"GAMBREL\"}]}}],\"wear\":{\"rubble\":0.6,\"overgrowth\":["
                + "{\"block\":\"minecraft:vine\",\"at\":\"SIDE\",\"chance\":0.4,\"length\":[1,6]},{\"block\":\"minecraft:moss_carpet\",\"at\":\"GROUND\",\"chance\":0.5,\"radius\":4}]}}");
        recipes.put("rough rock", joined("{\"stem\":{\"length\":18,\"radius\":[2,4],\"roughness\":0.9,\"lean\":30},\"children\":["
                + "{\"at\":0.6,\"stem\":{\"length\":9,\"pitch\":20}},{\"at\":1,\"blob\":{\"radius\":4,\"roughness\":0.7}}]}"));
        recipes.put("branches", joined("{\"stem\":{\"length\":10},\"children\":[{\"branches\":{\"count\":8,\"pitch\":35,\"part\":{\"stem\":{\"length\":7}}}}]}"));
        recipes.put("field", joined("{\"field\":{\"height\":16,\"radius\":5,\"erosion\":0.8,\"scale\":2,\"holes\":0.6}}"));
        recipes.put("winding stem", joined("{\"stem\":{\"length\":16,\"helixRadius\":2.5,\"helixTurns\":2}}"));
        return recipes;
    }

    private static String joined(String part) {
        return "{\"variants\":1,\"joined\":true,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}],\"parts\":[" + part + "],"
                + "\"decorations\":[{\"block\":\"minecraft:vine\",\"at\":\"SIDE\",\"chance\":0.3,\"length\":[1,5]}]}";
    }

    @Test
    public void everyRecipeBakesAsWhenTheDigestsWereTaken() throws Exception {
        Map<String, String> actual = new TreeMap<>();
        for (Map.Entry<String, String> recipe : recipes().entrySet()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (double decay : DECAYS) {
                for (int seed = 0; seed < 3; seed++) {
                    IrisObject object = fixture.written(recipe.getValue()).bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow();
                    digest.update((object.getW() + "x" + object.getH() + "x" + object.getD() + "\n").getBytes(StandardCharsets.UTF_8));
                    object.getBlocks().forEach((position, state) -> digest.update((position.getBlockX() + "," + position.getBlockY() + "," + position.getBlockZ()
                            + "=" + state.key() + "\n").getBytes(StandardCharsets.UTF_8)));
                }
            }
            actual.put(recipe.getKey(), HexFormat.of().formatHex(digest.digest(), 0, 8));
        }
        assertEquals(new TreeMap<>(DIGESTS), actual);
    }
}
