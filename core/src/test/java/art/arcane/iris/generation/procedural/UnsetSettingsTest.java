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

import art.arcane.iris.generation.procedural.part.PartBlob;
import art.arcane.iris.generation.procedural.part.PartCluster;
import art.arcane.iris.generation.procedural.part.PartColony;
import art.arcane.iris.generation.procedural.part.PartHand;
import art.arcane.iris.generation.procedural.part.PartStem;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/** Writing out what a setting stands for when it is left out gives the same blocks as leaving it out. */
public class UnsetSettingsTest {
    /** A part that uses every such setting of a class, with room for more settings. */
    private static final Map<Class<?>, String> PARTS = Map.of(
            ProceduralPart.class, "{\"stem\":{\"length\":9,\"pitch\":50},\"children\":[{\"blob\":{\"radius\":3}%s}]}",
            PartBlob.class, "{\"blob\":{\"shell\":0%s}}",
            PartCluster.class, "{\"cluster\":{\"layout\":\"RING\",\"count\":7,\"part\":{\"stem\":{\"length\":3}}%s}}",
            PartColony.class, "{\"colony\":{\"pitch\":20,\"trunk\":5%s}}",
            PartHand.class, "{\"hand\":{\"pitch\":20%s}}");
    private static final String CHILD = "{\"stem\":{\"length\":6,\"pitch\":37,\"azimuth\":113},\"children\":[{\"stem\":{\"length\":7%s}}]}";
    private static final String COPY = "{\"cluster\":{\"layout\":\"RING\",\"count\":1,\"facing\":90,\"radius\":3,\"part\":{\"stem\":{\"length\":8,\"lean\":40%s}}}}";
    private static final String BENT = "{\"stem\":{\"length\":12,\"radius\":2,\"lean\":30,\"bend\":80%s}}";
    private static final double WRITTEN = 4;

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private List<Map<String, String>> baked(String part, String more) {
        String recipe = """
                {"variants":4,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[%s]}""";
        return fixture.written(recipe.formatted(part.formatted(more))).variants().stream().map(BakedBlocks::of).toList();
    }

    @Test
    public void aNumberOrAnotherSettingStandsInForASettingLeftOut() {
        List<String> compared = new ArrayList<>();
        for (Map.Entry<Class<?>, String> part : PARTS.entrySet()) {
            for (Field setting : part.getKey().getDeclaredFields()) {
                Unset unset = setting.getAnnotation(Unset.class);
                if (unset == null || setting.getType() != ProceduralValue.class) {
                    continue;
                }
                String name = part.getKey().getSimpleName() + "." + setting.getName();
                if (unset.value() == UnsetValue.NUMBER) {
                    compare(name, part.getValue(), "", with(setting.getName(), unset.number()));
                    compared.add(name);
                } else if (unset.value() == UnsetValue.SETTING && isValue(part.getKey(), unset.setting())) {
                    String other = with(unset.setting(), WRITTEN);
                    compare(name, part.getValue(), other, other + with(setting.getName(), WRITTEN));
                    compared.add(name);
                }
            }
        }
        assertEquals(List.of("PartBlob.depth", "PartBlob.height", "PartCluster.radius", "PartColony.azimuth", "PartHand.azimuth", "ProceduralPart.at"),
                compared.stream().sorted().toList());
    }

    private void compare(String name, String part, String without, String written) {
        assertEquals(name, baked(part, without), baked(part, written));
        assertNotEquals(name + " does something", baked(part, without), baked(part, written.substring(0, written.lastIndexOf(':')) + ":0.2"));
    }

    private static String with(String setting, double value) {
        return ",\"" + setting + "\":" + value;
    }

    private static boolean isValue(Class<?> type, String setting) {
        try {
            return type.getDeclaredField(setting).getType() == ProceduralValue.class;
        } catch (NoSuchFieldException missing) {
            throw new AssertionError(type.getSimpleName() + " has no " + setting, missing);
        }
    }

    @Test
    public void aStemCarriesOnItsParentsDirection() throws NoSuchFieldException {
        assertEquals(UnsetValue.PARENT, unset(PartStem.class, "pitch"));
        assertEquals(UnsetValue.PARENT, unset(PartStem.class, "azimuth"));
        assertEquals(baked(CHILD, ""), baked(CHILD, with("pitch", 37) + with("azimuth", 113)));
        assertNotEquals(baked(CHILD, ""), baked(CHILD, with("pitch", 80)));
    }

    @Test
    public void aCopyLeansAwayFromTheCenterOfItsCluster() throws NoSuchFieldException {
        assertEquals(UnsetValue.OUTWARD, unset(PartStem.class, "facing"));
        assertEquals(baked(COPY, ""), baked(COPY, with("facing", 90)));
        assertNotEquals(baked(COPY, ""), baked(COPY, with("facing", 270)));
    }

    @Test
    public void aStemKeepsItsWidthAndBendsEvenly() {
        String linear = ":[[0,0],[1,1]]";
        assertEquals(baked(BENT, ""), baked(BENT, ",\"taper\":1,\"leanCurve\"" + linear + ",\"bendCurve\"" + linear));
        assertEquals("cleared again", baked(BENT, ""), baked(BENT, ",\"taper\":null,\"leanCurve\":null,\"bendCurve\":null"));
    }

    private static UnsetValue unset(Class<?> type, String setting) throws NoSuchFieldException {
        return type.getDeclaredField(setting).getAnnotation(Unset.class).value();
    }
}
