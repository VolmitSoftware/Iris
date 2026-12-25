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

import art.arcane.iris.generation.procedural.part.ProceduralDecoration;
import art.arcane.iris.generation.procedural.part.ProceduralFixture;
import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.procedural.part.ProceduralWear;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** What the settings of a recipe offer in the editors. */
public class RecipeSettingsSchemaTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final EmptySchemaPack pack = new EmptySchemaPack();

    @Test
    public void lootOffersTheTablesOfThePackAndOfTheGame() {
        for (Class<?> type : List.of(ProceduralFixture.class, ProceduralDecoration.class)) {
            assertOptions("{open:true,sources:[{kind:resource,type:loot},{kind:registry,key:loot_table,prefixes:false,namespaces:false,shortNames:false,tags:false}]}",
                    settings(type).getJSONObject("loot").getJSONObject("items"));
        }
    }

    @Test
    public void aSpawnerOffersTheEntitiesOfTheGame() {
        for (Class<?> type : List.of(ProceduralFixture.class, ProceduralDecoration.class)) {
            assertOptions("{open:true,sources:[{kind:registry,key:entity_type,prefixes:false,namespaces:false,shortNames:true,tags:false}]}",
                    settings(type).getJSONObject("spawner"));
        }
    }

    @Test
    public void takesOffersTheRolesOfTheThemesAndAnyOther() {
        for (Class<?> type : List.of(ProceduralMaterial.class, ProceduralDecoration.class)) {
            assertOptions("{open:true,sources:[{kind:local,path:'themes[].materials[].role'}]}", settings(type).getJSONObject("takes"));
        }
    }

    @Test
    public void wearHasTheLimitsOfAShare() {
        JSONObject wear = settings(ProceduralWear.class);
        for (String share : List.of("decay", "rubble")) {
            assertEquals(share, 0D, wear.getJSONObject(share).getDouble("minimum"), 0);
            assertEquals(share, 1D, wear.getJSONObject(share).getDouble("maximum"), 0);
        }
    }

    /** A snippet's own schema takes its settings or the name of a file with them. */
    private JSONObject settings(Class<?> type) {
        JSONObject schema = new SchemaBuilder(type, pack.data()).construct();
        return (schema.has("anyOf") ? schema.getJSONArray("anyOf").getJSONObject(0) : schema).getJSONObject("properties");
    }

    private static void assertOptions(String expected, JSONObject setting) {
        assertFalse(setting.has("x-free-text"));
        assertEquals(new JSONObject(expected).toString(), setting.getJSONObject("x-options").toString());
    }
}
