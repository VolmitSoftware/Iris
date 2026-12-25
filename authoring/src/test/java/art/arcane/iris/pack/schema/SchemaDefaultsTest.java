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

package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.cave.CaveValue;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MapKeys;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.json.JSONTokener;
import com.google.gson.Gson;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SchemaDefaultsTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final EmptySchemaPack pack = new EmptySchemaPack();

    @Test
    public void defaultsAreTheJsonAPackWouldWrite() {
        JSONObject properties = new SchemaBuilder(Model.class, pack.data()).construct().getJSONObject("properties");

        assertEquals(5, properties.getJSONObject("count").get("default"));
        assertEquals("0.25", JSONObject.valueToString(properties.getJSONObject("share").get("default")));
        assertEquals(Boolean.TRUE, properties.getJSONObject("enabled").get("default"));
        assertEquals("say \"hi\"", properties.getJSONObject("text").get("default"));
        assertEquals("", properties.getJSONObject("blank").get("default"));
        assertEquals("RIGHT", properties.getJSONObject("side").get("default"));
        assertEquals("[\"a\",\"b\"]", properties.getJSONObject("names").getJSONArray("default").toString());
        assertEquals("{}", properties.getJSONObject("tags").getJSONObject("default").toString());
        assertEquals("{\"size\":3}", properties.getJSONObject("part").getJSONObject("default").toString());
        assertEquals("[3,8]", properties.getJSONObject("range").getJSONArray("default").toString());
        assertEquals("7", JSONObject.valueToString(properties.getJSONObject("cave").get("default")));
    }

    @Test
    public void unsetSettingsHaveNoDefault() {
        JSONObject properties = new SchemaBuilder(Model.class, pack.data()).construct().getJSONObject("properties");

        assertFalse(properties.getJSONObject("unset").has("default"));
    }

    @Test
    public void docIsThePlainDescription() {
        JSONObject count = new SchemaBuilder(Model.class, pack.data()).construct().getJSONObject("properties").getJSONObject("count");

        assertEquals("How many.", count.getString("x-doc"));
    }

    @Test
    public void nestedListsAreWrittenInFull() {
        JSONArray tiers = new SchemaBuilder(IrisHydrology.class, pack.data()).construct()
                .getJSONObject("properties").getJSONObject("tiers").getJSONArray("default");

        assertEquals(new IrisHydrology().getTiers().size(), tiers.length());
        assertEquals(new IrisHydrology().getTiers().getFirst().getName(), tiers.getJSONObject(0).getString("name"));
    }

    @Test
    public void defaultsReadTheSameAsThePackGsonWritesThem() throws ReflectiveOperationException {
        Gson gson = pack.data().getGson();
        for (ResourceLoader<? extends IrisRegistrant> loader : pack.data().getLoaders().values()) {
            if (!loader.supportsSchemas()) {
                continue;
            }
            Class<? extends IrisRegistrant> type = loader.getObjectClass();
            IrisRegistrant fresh = type.getConstructor().newInstance();
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(fresh);
                if (value != null) {
                    assertEquals(type.getSimpleName() + "." + field.getName(),
                            JSONObject.valueToString(new JSONTokener(gson.toJson(value)).nextValue()),
                            JSONObject.valueToString(SchemaDefaults.json(value)));
                }
            }
        }
    }

    public enum Side {
        LEFT,
        RIGHT
    }

    @Description("A part.")
    public static class Part {
        @Description("Size.")
        private int size = 3;
    }

    @Description("Default model.")
    public static class Model {
        @Description("How many.")
        private int count = 5;

        @Description("Share.")
        private double share = 0.25D;

        @Description("Enabled.")
        private boolean enabled = true;

        @FreeText
        @Description("Text.")
        private String text = "say \"hi\"";

        @FreeText
        @Description("Blank.")
        private String blank = "";

        @Description("Side.")
        private Side side = Side.RIGHT;

        @ArrayType(type = String.class)
        @FreeText
        @Description("Names.")
        private KList<String> names = new KList<>("a", "b");

        @MapKeys(MapKeys.Kind.FREE_TEXT)
        @FreeText
        @Description("Tags.")
        private KMap<String, String> tags = new KMap<>();

        @Description("Part.")
        private Part part = new Part();

        @Description("Range.")
        private ProceduralValue range = ProceduralValue.range(3, 8);

        @Description("Cave.")
        private CaveValue cave = CaveValue.of(7);

        @FreeText
        @Description("Unset.")
        private String unset = null;
    }
}
