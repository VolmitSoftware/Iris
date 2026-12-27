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

import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The room a variant is said to take at most holds the variant that is baked, and not much more. */
public class SizeBoundTest {
    private static final String MATERIALS = "\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"},{\"role\":\"cap\",\"block\":\"minecraft:glowstone\"},"
            + "{\"role\":\"leaf\",\"block\":\"minecraft:oak_leaves\"}]";
    /** Parts of every kind, in all the ways that move where their blocks lie. */
    private static final Map<String, String> PARTS = parts();
    private static final List<String> SETTINGS = List.of("", ",\"joined\":true", ",\"sink\":0.3", ",\"wear\":{\"decay\":[0.1,0.9]}",
            decorated("ABOVE", 1), decorated("BELOW", 6), decorated("SIDE", 5), decorated("TOP", 1), decorated("BOTTOM", 4), decorated("TIPS", 1),
            decorated("GROUND", 1), decorated("SIDE", 5) + ",\"sink\":0.4,\"joined\":true",
            ",\"wear\":{\"decay\":0.5,\"overgrowth\":[{\"block\":\"minecraft:vine\",\"at\":\"SIDE\",\"chance\":1,\"length\":[1,9]},{\"block\":\"minecraft:moss_carpet\",\"at\":\"GROUND\",\"chance\":1,\"radius\":[2,7]}]}");

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static Map<String, String> parts() {
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("stem", "{\"stem\":{\"length\":[6,18],\"radius\":[0.5,3],\"lean\":[0,70],\"bend\":[0,90],\"droop\":[0,40],\"sway\":[0,3],\"roughness\":0.8,\"jitter\":0.5}}");
        parts.put("tapering stem", "{\"stem\":{\"length\":[6,18],\"radius\":[0.5,4],\"taper\":[[0,1],[1,0.2]],\"pitch\":[-30,90],\"wave\":[0,3]}}");
        parts.put("winding stem", "{\"stem\":{\"length\":16,\"helixRadius\":[1,4],\"helixTurns\":2}}");
        for (String section : List.of("SQUARE", "DIAMOND", "HEX")) {
            parts.put(section + " stem", "{\"stem\":{\"length\":[6,14],\"radius\":[1,3],\"section\":\"" + section + "\",\"lean\":[0,50],\"facing\":[0,360]}}");
            parts.put(section + " blob", "{\"blob\":{\"radius\":[1,5],\"section\":\"" + section + "\",\"stretchX\":[0.5,2]}}");
        }
        parts.put("blob", "{\"blob\":{\"radius\":[1,6],\"height\":[2,9],\"depth\":[0,4],\"stretchZ\":[0.5,2],\"roughness\":0.6,\"jitter\":0.5}}");
        parts.put("open blob", "{\"blob\":{\"radius\":[3,6],\"shell\":1,\"open\":true,\"profile\":{\"shape\":\"bell\"}}}");
        parts.put("field", "{\"field\":{\"height\":[8,20],\"radius\":[3,8],\"erosion\":0.8,\"scale\":2,\"holes\":0.6,\"ledges\":0.7}}");
        parts.put("leaning field", "{\"field\":{\"height\":18,\"radius\":[2,5],\"lean\":[0,40],\"stretch\":[0.5,2],\"terraces\":0.5,\"cracks\":0.5,\"undercut\":0.5}}");
        parts.put("branches", "{\"stem\":{\"length\":10},\"children\":[{\"role\":\"cap\",\"branches\":{\"count\":[3,9],\"pitch\":[-20,60],\"part\":{\"stem\":{\"length\":[3,8]},"
                + "\"children\":[{\"at\":1,\"role\":\"leaf\",\"blob\":{\"radius\":[1,3]}}]}}}]}");
        parts.put("colony", "{\"colony\":{\"radius\":[3,8],\"height\":[5,9],\"droop\":0.5,\"sweep\":0.5,\"part\":{\"stem\":{\"length\":3}}}}");
        parts.put("hand", "{\"hand\":{\"size\":[6,16],\"gnarl\":1,\"buried\":[0,1.4],\"wrist\":[-60,60],\"elbow\":[-60,90],\"claws\":[0,2],\"broken\":0.3,\"missing\":0.2,"
                + "\"pitch\":[-40,90],\"arm\":{\"elbows\":[1,3],\"length\":[0,3]},\"part\":{\"role\":\"cap\",\"stem\":{\"length\":[2,5]}}}}");
        parts.put("bare hand", "{\"hand\":{\"pose\":\"CLAW\",\"into\":\"LIMP\",\"blend\":[0,1],\"size\":14,\"flesh\":0,\"sinews\":2,\"joints\":2}}");
        parts.put("hand with a pool", "{\"hand\":{\"pose\":\"CUPPED\",\"size\":[10,24],\"poolRole\":\"leaf\",\"fallRole\":\"cap\"}}");
        for (String pair : List.of("PALMS", "EDGES", "TIPS", "CROSSED")) {
            parts.put(pair + " hands", "{\"hand\":{\"pair\":\"" + pair + "\",\"size\":[6,12],\"gap\":[0,3],\"facing\":[0,360]}}");
        }
        parts.put("cluster", "{\"cluster\":{\"layout\":\"RING\",\"count\":[3,9],\"radius\":[2,7],\"tilt\":[0,60],\"part\":{\"stem\":{\"length\":[2,7]}}}}");
        parts.put("scattered on what is there", "{\"blob\":{\"radius\":5},\"children\":[{\"role\":\"cap\",\"cluster\":{\"layout\":\"SURFACE\",\"count\":8,\"part\":{\"stem\":{\"length\":3}}}}]}");
        parts.put("carved", "{\"blob\":{\"radius\":6}},{\"mode\":\"CARVE\",\"offset\":{\"x\":3},\"blob\":{\"radius\":5}}");
        parts.put("one of several", "{\"choose\":[{\"part\":{\"stem\":{\"length\":20}}},{\"part\":{\"blob\":{\"radius\":2}}}]},{\"offset\":{\"x\":[-6,6],\"y\":[-4,4]},\"blob\":{\"radius\":2}}");
        parts.put("building", "{\"building\":{\"width\":[7,11],\"depth\":[7,9],\"storeys\":[1,2]}}");
        return parts;
    }

    private static String decorated(String spot, int length) {
        return ",\"decorations\":[{\"block\":\"minecraft:glowstone\",\"at\":\"" + spot + "\",\"chance\":1,\"length\":[1," + length + "],\"radius\":[1,6]}]";
    }

    @Test
    public void everyPartWithEverySettingStaysInItsRoom() {
        for (Map.Entry<String, String> part : PARTS.entrySet()) {
            for (String settings : SETTINGS) {
                String recipe = "{\"variants\":8,\"seed\":5," + MATERIALS + ",\"parts\":[" + part.getValue() + "]" + settings + "}";
                assertFalse(part.getKey() + settings, assertHolds(part.getKey() + settings, fixture.written(recipe)).isEmpty());
            }
        }
    }

    @Test
    public void everySampleRecipeStaysInItsRoomAndFillsMostOfIt() throws Exception {
        List<Double> loose = new ArrayList<>();
        for (String path : fixture.definitionPaths()) {
            loose.addAll(assertHolds(path, fixture.resolved(path)));
        }
        double mean = loose.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        assertTrue("on average " + mean + " times as wide", mean < 1.3);
    }

    /** How many times as wide as the object the room is, for each variant. */
    private static List<Double> assertHolds(String name, ProceduralVariants variants) {
        List<Double> loose = new ArrayList<>();
        for (int index = 0; index < variants.variantCount(); index++) {
            PooledVariant variant = variants.pool().get(index);
            Optional<VariantSize> known = variant.largest();
            Optional<IrisObject> baked = variants.previewVariant(index);
            if (baked.isEmpty()) {
                continue;
            }
            VariantSize real = VariantSize.of(baked.get());
            VariantSize most = known.orElseThrow(() -> new AssertionError(name + " has blocks"));
            String sizes = name + "#" + index + " is " + real + ", at most " + most;
            assertTrue(sizes, real.width() <= most.width() && real.height() <= most.height() && real.depth() <= most.depth());
            assertTrue(sizes, real.lowest() >= most.lowest() && real.highest() <= most.highest());
            loose.add(Math.max(most.width(), most.depth()) / (double) Math.max(real.width(), real.depth()));
        }
        return loose;
    }

    @Test
    public void theRoomIsKnownWithoutTouchingWhatTheBakeDraws() throws Exception {
        for (String path : fixture.definitionPaths().subList(0, 8)) {
            ProceduralVariants variants = fixture.resolved(path);
            Map<String, String> before = BakedBlocks.of(fixture.resolved(path).variant(new RNG(3)).orElseThrow());
            variants.pool().forEach(PooledVariant::largest);
            assertEquals(path, before, BakedBlocks.of(variants.variant(new RNG(3)).orElseThrow()));
        }
    }
}
