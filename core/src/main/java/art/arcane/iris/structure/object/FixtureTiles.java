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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;

/** Block entities of blocks that hold something. */
public final class FixtureTiles {
    /** Seeds pass through JSON, where larger numbers lose their last digits. */
    private static final long SEED_MASK = (1L << 48) - 1;
    /** The brightest place in the Nether a monster still comes out of a spawner at. */
    private static final int DARK_ENOUGH = 11;

    private FixtureTiles() {
    }

    /** What a saved copy of the block keeps, the first of the game's loot tables standing in for the roll; null for nothing. */
    public static TileData saved(NativeBlockState state, ObjectFixture fixture) {
        return of(state, fixture, fixture.loot().stream().filter(ObjectFixture::isGameTable).findFirst().orElse(null), 0, false);
    }

    /** The block entity data of the block in a datapack. Every version one is exported for reads sign lines as plain text. */
    public static KMap<String, Object> exported(ObjectFixture fixture, String table) {
        return properties(fixture, table, 0, DataVersion.getLatest(), false);
    }

    /**
     * @param table      the loot table of the game the container is filled from when it is opened; null for none
     * @param seed       what the loot is rolled with; 0 rolls anew every time
     * @param fullbright whether the dimension is lit evenly
     */
    static TileData of(NativeBlockState state, ObjectFixture fixture, String table, long seed, boolean fullbright) {
        KMap<String, Object> properties = properties(fixture, table, seed, IrisPlatforms.isBound()
                ? DataVersion.forMinecraftVersion(IrisPlatforms.get().minecraftVersion()) : DataVersion.getLatest(), fullbright);
        return properties.isEmpty() ? null : TileData.of(state, properties);
    }

    static KMap<String, Object> properties(ObjectFixture fixture, String table, long seed, DataVersion version, boolean fullbright) {
        boolean oldest = version == DataVersion.V1_20_1 || version == DataVersion.V1_21_1;
        KMap<String, Object> properties = new KMap<>();
        if (fixture.spawner() != null) {
            KMap<String, Object> entity = new KMap<>();
            entity.put("id", fixture.spawner());
            KMap<String, Object> spawn = new KMap<>();
            spawn.put("entity", entity);
            // Light and darkness are one number in 1.20.1 and 1.21.1, so without rules of its own the spawner stays idle there.
            if (oldest && fullbright) {
                spawn.put("custom_spawn_rules", new KMap<String, Object>()
                        .qput("block_light_limit", darkEnough()).qput("sky_light_limit", darkEnough()));
            }
            properties.put("SpawnData", spawn);
        }
        if (!fixture.sign().isEmpty()) {
            KMap<String, Object> text = new KMap<>();
            // Minecraft 1.20.1 and 1.21.1 read sign lines as JSON, later versions as plain text.
            text.put("messages", messages(fixture.sign(), oldest));
            properties.put("front_text", text);
        }
        if (table != null) {
            properties.put("LootTable", table);
            if (seed != 0) {
                properties.put("LootTableSeed", seed & SEED_MASK | 1);
            }
        }
        return properties;
    }

    private static KMap<String, Object> darkEnough() {
        return new KMap<String, Object>().qput("min_inclusive", 0).qput("max_inclusive", DARK_ENOUGH);
    }

    private static List<String> messages(List<String> sign, boolean json) {
        List<String> messages = new ArrayList<>(PackLimits.SIGN_LINES);
        for (int line = 0; line < PackLimits.SIGN_LINES; line++) {
            String text = line < sign.size() ? sign.get(line) : "";
            messages.add(json ? new JsonPrimitive(text).toString() : text);
        }
        return messages;
    }
}
