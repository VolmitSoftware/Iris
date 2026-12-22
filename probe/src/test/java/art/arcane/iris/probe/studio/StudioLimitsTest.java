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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.pack.PackLimits;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class StudioLimitsTest {
    private final JsonObject limits = StudioDataFixture.json("limits.json").getAsJsonObject();

    @Test
    public void everyPublicValidationConstantIsExported() throws IllegalAccessException {
        for (Class<?> type : new Class<?>[]{PackLimits.class, HydrologySettings.class}) {
            JsonObject exported = limits.getAsJsonObject(type.getSimpleName());
            int constants = 0;
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isPublic(field.getModifiers()) && Modifier.isStatic(field.getModifiers()) && field.getType().isPrimitive()) {
                    assertEquals(field.getName(), ((Number) field.get(null)).doubleValue(), exported.get(field.getName()).getAsDouble(), 0D);
                    constants++;
                }
            }
            assertEquals(type.getSimpleName(), constants, exported.size());
            assertTrue(type.getSimpleName(), constants > 0);
        }
    }

    @Test
    public void theLimitsStudioRepeatsTodayKeepTheirValues() {
        assertEquals("{\"MIN_HEIGHT\":16,\"MAX_HEIGHT\":4064,\"MIN_MIN_Y\":-2032,\"MAX_MIN_Y\":2031,\"HEIGHT_STEP\":16}",
                limits.get("IrisDimensionType").toString());
        assertEquals(16D, limits.getAsJsonObject("IrisHydrologyPolicy").get("MAX_MULTIPLIER").getAsDouble(), 0D);
        assertEquals(4194304, limits.getAsJsonObject("HydrologySettings").get("MAX_LAKE_AREA").getAsInt());
        assertEquals(1000, limits.getAsJsonObject("Weighted").get("MAX_WEIGHT").getAsInt());
    }

    @Test
    public void limitsTheSchemaCannotStateAreExported() {
        assertEquals("{\"MINIMUM_DIMENSION\":1,\"MAXIMUM_DIMENSION\":16384,\"MAXIMUM_PIXELS\":16777216,\"MAXIMUM_SMOOTHING_RADIUS\":32}",
                limits.get("IrisImageMapCompiler").toString());
        assertEquals("{\"MINIMUM_SCALE\":1.0E-6,\"MAXIMUM_COLOR_TOLERANCE\":441.672956}", limits.get("IrisImageMap").toString());
        assertEquals("{\"DEFAULT_SIZE\":16,\"MAX_WIDTH\":128,\"MAX_HEIGHT\":192,\"MAX_DEPTH\":128,\"MAX_VOLUME\":2097152}",
                limits.get("PlanarJigsawWorkcellResolver").toString());
        assertEquals("{\"MAX_FEATURES\":64,\"MIN_FAULT_LENGTH\":200,\"MIN_GALLERY_LENGTH\":48,\"MIN_GALLERY_RADIUS\":12,\"MIN_GALLERY_HEIGHT\":16}",
                limits.get("SubterrainPlanner").toString());
        JsonObject pack = limits.getAsJsonObject("PackLimits");
        assertEquals(64, pack.get("MAX_PROCEDURAL_VARIANTS").getAsInt());
        assertEquals(16, pack.get("MAX_PROCEDURAL_ROOT_EXTENSION").getAsInt());
        assertEquals(24, pack.get("MAX_PROCEDURAL_PART_DEPTH").getAsInt());
        assertEquals(2048, limits.getAsJsonObject("HydrologySettings").get("MAX_LAKE_SPAN").getAsInt());
        assertEquals(512, limits.getAsJsonObject("HydrologySettings").get("MAX_REACH_EXTENT").getAsInt());
    }

    @Test
    public void namedLimitsAgreeWithTheSchema() {
        JsonObject definitions = StudioDataFixture.json("schemas.json").getAsJsonObject().getAsJsonObject("definitions");
        assertEquals("{\"MAX_FRACTURE_DEPTH\":32,\"MIN_SCALE\":1.0E-5,\"MIN_EXPONENT\":0.01562,\"MAX_EXPONENT\":64.0,\"MAX_CACHE_SIZE\":8192}",
                limits.get("IrisGeneratorStyle").toString());
        JsonObject style = properties(definitions, "obj-art-arcane-iris-generation-noise-irisgeneratorstyle");
        assertEquals(0.00001D, style.getAsJsonObject("zoom").get("minimum").getAsDouble(), 0D);
        assertEquals(0.01562D, style.getAsJsonObject("exponent").get("minimum").getAsDouble(), 0D);
        assertEquals(64D, style.getAsJsonObject("exponent").get("maximum").getAsDouble(), 0D);
        assertEquals(8192, style.getAsJsonObject("cacheSize").get("maximum").getAsInt());
        assertEquals("{\"MAXIMUM_ANGLE\":360.0}", limits.get("IrisStaticObjectRotation").toString());
        JsonObject rotation = properties(definitions, "obj-art-arcane-iris-structure-object-irisstaticobjectrotation");
        assertEquals(-360D, rotation.getAsJsonObject("x").get("minimum").getAsDouble(), 0D);
        assertEquals(360D, rotation.getAsJsonObject("x").get("maximum").getAsDouble(), 0D);
    }

    private static JsonObject properties(JsonObject definitions, String name) {
        JsonObject definition = definitions.getAsJsonObject(name);
        return (definition.has("anyOf") ? definition.getAsJsonArray("anyOf").get(0).getAsJsonObject() : definition)
                .getAsJsonObject("properties");
    }

    @Test
    public void hydrologyRangesSayWhichNumbersTheyTake() {
        JsonObject ranges = limits.getAsJsonObject("hydrologyRanges");
        assertEquals("{\"whole\":true,\"allowsZero\":true}", ranges.get("ponds.freeboard").toString());
        assertEquals("{\"whole\":false,\"allowsZero\":false}", ranges.get("underground.grottos.radius").toString());
    }
}
